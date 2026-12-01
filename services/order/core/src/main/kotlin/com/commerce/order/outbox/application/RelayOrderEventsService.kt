package com.commerce.order.outbox.application

import com.commerce.order.common.application.MonotonicClock
import com.commerce.order.outbox.application.dto.ClaimedOrderEvent
import com.commerce.order.outbox.domain.backoffSeconds
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

@Service
class RelayOrderEventsService(
    private val orderEventRepository: OrderEventRepository,
    private val eventPublisher: EventPublisher,
    private val clock: Clock,
    private val relayPolicy: RelayPolicy,
    private val monotonicClock: MonotonicClock,
    private val transactionTemplate: TransactionTemplate,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    operator fun invoke(): Int {
        val token = UUID.randomUUID().toString()
        val claimedEvents = checkNotNull(
            transactionTemplate.execute {
                val now = clock.instant()
                orderEventRepository.claim(
                    limit = BATCH_SIZE,
                    now = now,
                    leaseUntil = now.plus(relayPolicy.lease),
                    token = token,
                )
            },
        )
        val futures = publishAll(
            claimedEvents = claimedEvents,
            deadlineNanos = monotonicClock.nanoTime() + TimeUnit.SECONDS.toNanos(PUBLISH_DEADLINE_SECONDS),
        )
        val ackDeadlineNanos = monotonicClock.nanoTime() + TimeUnit.SECONDS.toNanos(ACK_DEADLINE_SECONDS)
        claimedEvents.forEach { claimed ->
            recordPublish(
                claimed = claimed,
                acknowledged = acknowledged(
                    claimed = claimed,
                    future = futures[claimed.id],
                    deadlineNanos = ackDeadlineNanos,
                ),
                token = token,
            )
        }
        return claimedEvents.size
    }

    private fun publishAll(
        claimedEvents: List<ClaimedOrderEvent>,
        deadlineNanos: Long,
    ): Map<Long, CompletableFuture<*>> {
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
            try {
                futures[claimed.id] = eventPublisher.publish(
                    key = claimed.orderId.toString(),
                    value = claimed.payload,
                )
            } catch (exception: Exception) {
                log.warn("event {} publish failed, broker down, rest of batch skipped", claimed.id, exception)
                break
            }
        }
        return futures
    }

    private fun acknowledged(claimed: ClaimedOrderEvent, future: CompletableFuture<*>?, deadlineNanos: Long): Boolean {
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
            log.warn("event {} publish failed, retry later", claimed.id, exception)
            return false
        }
    }

    private fun recordPublish(claimed: ClaimedOrderEvent, acknowledged: Boolean, token: String) {
        if (!acknowledged && claimed.attempts + 1 >= ALERT_AFTER) {
            log.error(
                "ALERT event {} order={} failed {} times; later events of this order are waiting",
                claimed.id,
                claimed.orderId,
                claimed.attempts + 1,
            )
        }
        try {
            transactionTemplate.execute {
                if (acknowledged) {
                    orderEventRepository.markPublished(
                        id = claimed.id,
                        token = token,
                    )
                } else {
                    orderEventRepository.retry(
                        id = claimed.id,
                        token = token,
                        nextAttemptAt = clock.instant().plusSeconds(backoffSeconds(claimed.attempts)),
                    )
                }
            }
        } catch (exception: Exception) {
            log.warn("event {} record failed, lease will expire and it will be resent", claimed.id, exception)
        }
    }

    companion object {
        const val BATCH_SIZE = 50
        const val ALERT_AFTER = 10
        const val PUBLISH_DEADLINE_SECONDS = 5L
        const val ACK_DEADLINE_SECONDS = 5L
    }
}
