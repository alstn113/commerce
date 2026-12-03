package com.commerce.order.outbox.application

import com.commerce.order.common.application.MonotonicClock
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

@Component
class RelayPublishHandler(private val monotonicClock: MonotonicClock) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun <T> publishAll(
        eventName: String,
        claimedEvents: List<T>,
        idOf: (T) -> Long,
        publish: (T) -> CompletableFuture<*>,
    ): Map<Long, CompletableFuture<*>> {
        val deadlineNanos = monotonicClock.nanoTime() + TimeUnit.SECONDS.toNanos(PUBLISH_DEADLINE_SECONDS)
        val futures = mutableMapOf<Long, CompletableFuture<*>>()
        for (claimed in claimedEvents) {
            if (deadlineNanos - monotonicClock.nanoTime() <= 0L) {
                log.warn(
                    "publish deadline passed after {} of {} events, rest of batch skipped",
                    futures.size,
                    claimedEvents.size,
                )
                break
            }
            val id = idOf(claimed)
            try {
                futures[id] = publish(claimed)
            } catch (exception: Exception) {
                log.warn("{} {} publish failed, broker down, rest of batch skipped", eventName, id, exception)
                break
            }
        }
        return futures
    }

    fun ackDeadlineNanos(): Long {
        return monotonicClock.nanoTime() + TimeUnit.SECONDS.toNanos(ACK_DEADLINE_SECONDS)
    }

    fun acknowledged(
        eventName: String,
        id: Long,
        future: CompletableFuture<*>?,
        deadlineNanos: Long,
    ): Boolean {
        if (future == null) {
            return false
        }
        try {
            future.get(maxOf(deadlineNanos - monotonicClock.nanoTime(), 0L), TimeUnit.NANOSECONDS)
            return true
        } catch (exception: InterruptedException) {
            Thread.currentThread().interrupt()
            throw exception
        } catch (exception: Exception) {
            log.warn("{} {} publish failed, retry later", eventName, id, exception)
            return false
        }
    }

    companion object {
        const val ALERT_AFTER = 10
        const val PUBLISH_DEADLINE_SECONDS = 5L
        const val ACK_DEADLINE_SECONDS = 5L
    }
}
