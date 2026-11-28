package com.daon.commerce.display.viewing.infra.head

import com.daon.commerce.display.common.application.port.MonotonicClockPort
import com.daon.commerce.display.viewing.application.ViewingStatistics
import com.daon.commerce.display.viewing.application.exception.ExhibitionUnavailableException
import com.daon.commerce.display.viewing.application.port.ExhibitionHeadPort
import com.daon.commerce.display.viewing.domain.ClockSample
import com.daon.commerce.display.viewing.domain.ExhibitionHead
import com.daon.commerce.display.viewing.domain.HeadReading
import com.daon.commerce.display.viewing.domain.ViewingMetric
import com.daon.commerce.display.viewing.infra.head.config.ExhibitionHeadProperties
import com.daon.commerce.display.viewing.infra.persistence.repository.ExhibitionHeadQueryRepository
import com.github.benmanes.caffeine.cache.Caffeine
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
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

@Component
class LocalCachedExhibitionHeadAdapter(
    private val exhibitionHeadQueryRepository: ExhibitionHeadQueryRepository,
    private val monotonicClockPort: MonotonicClockPort,
    private val clock: Clock,
    private val viewingStatistics: ViewingStatistics,
    private val exhibitionHeadProperties: ExhibitionHeadProperties,
    private val headReadMeterBinder: HeadReadMeterBinder,
) : ExhibitionHeadPort,
    DisposableBean {
    private val log = LoggerFactory.getLogger(javaClass)
    private val entries = Caffeine
        .newBuilder()
        .maximumSize(exhibitionHeadProperties.maxEntries)
        .build<Long, Entry>()
    private val flights = ConcurrentHashMap<Long, CompletableFuture<Entry>>()
    private val knownSlots = Semaphore(exhibitionHeadProperties.knownReadConcurrency)
    private val unknownSlots = Semaphore(exhibitionHeadProperties.unknownReadConcurrency)
    private val readExecutor = Executors.newFixedThreadPool(
        exhibitionHeadProperties.knownReadConcurrency + exhibitionHeadProperties.unknownReadConcurrency,
    ) { task ->
        Thread(task, "display-head-read").apply { isDaemon = true }
    }

    override fun read(exhibitionId: Long): HeadReading {
        val entry = entries.getIfPresent(exhibitionId)
        if (entry != null) {
            val age = monotonicClockPort.nanoTime() - entry.confirmedAtNanos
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
        val requestedAt = monotonicClockPort.nanoTime()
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
        val remaining = exhibitionHeadProperties.readDeadline.toNanos() - (monotonicClockPort.nanoTime() - requestedAt)
        return load(exhibitionId, known = entries.getIfPresent(exhibitionId)?.head != null)
            .get(remaining.coerceAtLeast(1L), TimeUnit.NANOSECONDS)
    }

    private fun unreadable(exhibitionId: Long, cause: Exception): ExhibitionUnavailableException {
        viewingStatistics.count(ViewingMetric.CACHE_REQUESTS, LAYER_HEAD, RESULT_ERROR)
        log.warn("fresh head read failed: exhibition={} {}", exhibitionId, cause.javaClass.simpleName)
        return ExhibitionUnavailableException("fresh head could not be read", cause)
    }

    private fun fallback(exhibitionId: Long, previous: Entry?, cause: Exception): HeadReading {
        viewingStatistics.count(ViewingMetric.CACHE_REQUESTS, LAYER_HEAD, RESULT_ERROR)
        log.warn("head read failed: exhibition={} {}", exhibitionId, cause.javaClass.simpleName)
        if (previous == null) {
            throw ExhibitionUnavailableException("head could not be read", cause)
        }
        return readingOf(previous)
    }

    private fun load(exhibitionId: Long, known: Boolean): CompletableFuture<Entry> {
        val created = CompletableFuture<Entry>()
        val existing = flights.putIfAbsent(exhibitionId, created)
        if (existing != null) {
            return existing
        }
        val slots = if (known) knownSlots else unknownSlots
        if (!slots.tryAcquire()) {
            flights.remove(exhibitionId, created)
            created.completeExceptionally(IllegalStateException("head read slots are full"))
            return created
        }
        try {
            readExecutor.execute { fetch(exhibitionId, created, slots) }
        } catch (exception: RejectedExecutionException) {
            slots.release()
            flights.remove(exhibitionId, created)
            created.completeExceptionally(exception)
        }
        return created
    }

    private fun fetch(exhibitionId: Long, flight: CompletableFuture<Entry>, slots: Semaphore) {
        var loaded: Entry? = null
        var failure: Exception = IllegalStateException("head read did not finish")
        try {
            loaded = readHead(exhibitionId)
            entries.put(exhibitionId, loaded)
        } catch (exception: Exception) {
            failure = exception
        } finally {
            slots.release()
            flights.remove(exhibitionId, flight)
        }
        if (loaded != null) {
            flight.complete(loaded)
        } else {
            flight.completeExceptionally(failure)
        }
    }

    private fun readHead(exhibitionId: Long): Entry {
        val startedAt = monotonicClockPort.nanoTime()
        val sentAt = clock.instant()
        val result = exhibitionHeadQueryRepository.findHead(exhibitionId)
        val clockOffset = ClockSample(sentAt, clock.instant(), result.databaseNow).nearestOffset()
        headReadMeterBinder.record(monotonicClockPort.nanoTime() - startedAt)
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
