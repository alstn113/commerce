package com.commerce.display.viewing.infra.head

import com.commerce.display.common.application.MonotonicClock
import com.commerce.display.viewing.application.ExhibitionHeadReader
import com.commerce.display.viewing.application.ViewingStatistics
import com.commerce.display.viewing.application.exception.ExhibitionUnavailableException
import com.commerce.display.viewing.domain.ClockSample
import com.commerce.display.viewing.domain.ExhibitionHead
import com.commerce.display.viewing.domain.HeadReading
import com.commerce.display.viewing.domain.ViewingMetric
import com.commerce.display.viewing.infra.head.config.ExhibitionHeadProperties
import com.commerce.display.viewing.infra.persistence.repository.ExhibitionHeadQueryRepository
import com.github.benmanes.caffeine.cache.Caffeine
import io.github.resilience4j.bulkhead.Bulkhead
import io.github.resilience4j.bulkhead.BulkheadConfig
import io.github.resilience4j.bulkhead.BulkheadRegistry
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.DisposableBean
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

@Component
class LocalCachedExhibitionHeadAdapter(
    private val exhibitionHeadQueryRepository: ExhibitionHeadQueryRepository,
    private val monotonicClock: MonotonicClock,
    private val clock: Clock,
    private val viewingStatistics: ViewingStatistics,
    private val exhibitionHeadProperties: ExhibitionHeadProperties,
    private val headReadMeterBinder: HeadReadMeterBinder,
    private val bulkheadRegistry: BulkheadRegistry,
) : ExhibitionHeadReader,
    DisposableBean {
    private val log = LoggerFactory.getLogger(javaClass)
    private val entries = Caffeine
        .newBuilder()
        .maximumSize(exhibitionHeadProperties.maxEntries)
        .build<Long, Entry>()
    private val flights = ConcurrentHashMap<Long, CompletableFuture<Entry>>()
    private val knownBulkhead = bulkheadOf("exhibition-head-known", exhibitionHeadProperties.knownReadConcurrency)
    private val unknownBulkhead = bulkheadOf("exhibition-head-unknown", exhibitionHeadProperties.unknownReadConcurrency)
    private val readExecutor = Executors.newFixedThreadPool(
        exhibitionHeadProperties.knownReadConcurrency + exhibitionHeadProperties.unknownReadConcurrency,
    ) { task ->
        Thread(task, "display-head-read").apply { isDaemon = true }
    }

    override fun read(exhibitionId: Long): HeadReading {
        val entry = entries.getIfPresent(exhibitionId)
        if (entry != null) {
            val age = monotonicClock.nanoTime() - entry.confirmedAtNanos
            if (age < exhibitionHeadProperties.refreshAfter.toNanos()) {
                return hit(entry)
            }
            if (age < exhibitionHeadProperties.expireAfter.toNanos()) {
                load(exhibitionId, known = entry.head != null)
                return hit(entry)
            }
        }
        return readThrough(exhibitionId, entry)
    }

    override fun readFresh(exhibitionId: Long): HeadReading {
        val requestedAt = monotonicClock.nanoTime()
        try {
            val loaded = loadStartedAfter(exhibitionId, requestedAt)
            viewingStatistics.count(ViewingMetric.CACHE_REQUESTS, LAYER_HEAD, RESULT_MISS)
            return readingOf(loaded)
        } catch (exception: TimeoutException) {
            throw unreadable(exhibitionId, exception)
        } catch (exception: ExecutionException) {
            throw unreadable(exhibitionId, exception)
        } catch (exception: InterruptedException) {
            Thread.currentThread().interrupt()
            throw unreadable(exhibitionId, exception)
        }
    }

    fun clear() {
        entries.invalidateAll()
    }

    override fun destroy() {
        readExecutor.shutdownNow()
    }

    private fun hit(entry: Entry): HeadReading {
        viewingStatistics.count(ViewingMetric.CACHE_REQUESTS, LAYER_HEAD, RESULT_HIT)
        return readingOf(entry)
    }

    private fun readThrough(exhibitionId: Long, previous: Entry?): HeadReading {
        try {
            val loaded = load(exhibitionId, known = previous?.head != null).get(
                exhibitionHeadProperties.readDeadline.toNanos(),
                TimeUnit.NANOSECONDS,
            )
            viewingStatistics.count(ViewingMetric.CACHE_REQUESTS, LAYER_HEAD, RESULT_MISS)
            return readingOf(loaded)
        } catch (exception: TimeoutException) {
            return fallback(exhibitionId, previous, exception)
        } catch (exception: ExecutionException) {
            return fallback(exhibitionId, previous, exception)
        } catch (exception: InterruptedException) {
            Thread.currentThread().interrupt()
            return fallback(exhibitionId, previous, exception)
        }
    }

    private fun loadStartedAfter(exhibitionId: Long, requestedAt: Long): Entry {
        // 왜: 요청보다 먼저 시작한 읽기에 합류하면 이미 커밋된 쓰기를 못 볼 수 있어, 그런 읽기가 끝나면 한 번 더 읽는다
        var loaded = awaitLoad(exhibitionId, requestedAt)
        if (loaded.confirmedAtNanos - requestedAt < 0) {
            loaded = awaitLoad(exhibitionId, requestedAt)
        }
        return loaded
    }

    private fun awaitLoad(exhibitionId: Long, requestedAt: Long): Entry {
        val remaining = exhibitionHeadProperties.readDeadline.toNanos() - (monotonicClock.nanoTime() - requestedAt)
        return load(exhibitionId, known = entries.getIfPresent(exhibitionId)?.head != null)
            .get(remaining.coerceAtLeast(1L), TimeUnit.NANOSECONDS)
    }

    private fun unreadable(exhibitionId: Long, cause: Exception): ExhibitionUnavailableException {
        viewingStatistics.count(ViewingMetric.CACHE_REQUESTS, LAYER_HEAD, RESULT_ERROR)
        return ExhibitionUnavailableException("fresh head could not be read: exhibition=$exhibitionId", cause)
    }

    private fun fallback(exhibitionId: Long, previous: Entry?, cause: Exception): HeadReading {
        viewingStatistics.count(ViewingMetric.CACHE_REQUESTS, LAYER_HEAD, RESULT_ERROR)
        if (previous == null) {
            throw ExhibitionUnavailableException("head could not be read: exhibition=$exhibitionId", cause)
        }
        log.warn(
            "head read failed, keeping the previous reading: exhibition={} {}",
            exhibitionId,
            cause.javaClass.simpleName,
        )
        return readingOf(previous)
    }

    private fun load(exhibitionId: Long, known: Boolean): CompletableFuture<Entry> {
        val created = CompletableFuture<Entry>()
        val existing = flights.putIfAbsent(exhibitionId, created)
        if (existing != null) {
            return existing
        }
        val bulkhead = if (known) knownBulkhead else unknownBulkhead
        if (!bulkhead.tryAcquirePermission()) {
            flights.remove(exhibitionId, created)
            created.completeExceptionally(IllegalStateException("head read slots are full"))
            return created
        }
        try {
            readExecutor.execute { fetch(exhibitionId, created, bulkhead) }
        } catch (exception: RejectedExecutionException) {
            bulkhead.releasePermission()
            flights.remove(exhibitionId, created)
            created.completeExceptionally(exception)
        }
        return created
    }

    private fun fetch(exhibitionId: Long, flight: CompletableFuture<Entry>, bulkhead: Bulkhead) {
        var loaded: Entry? = null
        var failure: Exception = IllegalStateException("head read did not finish")
        try {
            loaded = readHead(exhibitionId)
            entries.put(exhibitionId, loaded)
        } catch (exception: Exception) {
            failure = exception
        } finally {
            bulkhead.onComplete()
            flights.remove(exhibitionId, flight)
        }
        if (loaded != null) {
            flight.complete(loaded)
        } else {
            flight.completeExceptionally(failure)
        }
    }

    private fun bulkheadOf(name: String, maxConcurrentCalls: Int): Bulkhead {
        val config = BulkheadConfig
            .custom()
            .maxConcurrentCalls(maxConcurrentCalls)
            .maxWaitDuration(Duration.ZERO)
            .writableStackTraceEnabled(false)
            .build()
        return bulkheadRegistry.bulkhead(name, config)
    }

    private fun readHead(exhibitionId: Long): Entry {
        val startedAt = monotonicClock.nanoTime()
        val sentAt = clock.instant()
        val result = exhibitionHeadQueryRepository.findHead(exhibitionId)
        val clockOffset = ClockSample(sentAt, clock.instant(), result.databaseNow).nearestOffset()
        headReadMeterBinder.record(monotonicClock.nanoTime() - startedAt)
        viewingStatistics.recordClockOffset(clockOffset)
        return Entry(head = result.head, confirmedAtNanos = startedAt, clockOffset = clockOffset)
    }

    private fun readingOf(entry: Entry): HeadReading {
        return HeadReading(
            head = entry.head,
            confirmedAtNanos = entry.confirmedAtNanos,
            clockOffset = entry.clockOffset,
        )
    }

    private class Entry(val head: ExhibitionHead?, val confirmedAtNanos: Long, val clockOffset: Duration)

    companion object {
        private const val LAYER_HEAD = "head"
        private const val RESULT_HIT = "hit"
        private const val RESULT_MISS = "miss"
        private const val RESULT_ERROR = "error"
    }
}
