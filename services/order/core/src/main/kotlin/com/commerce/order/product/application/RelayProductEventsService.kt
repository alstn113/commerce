package com.commerce.order.product.application

import com.commerce.order.common.application.MonotonicClock
import com.commerce.order.outbox.application.RelayPolicy
import com.commerce.order.outbox.domain.backoffSeconds
import com.commerce.order.product.application.dto.ClaimedProductEvent
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

@Service
class RelayProductEventsService(
    private val productEventRepository: ProductEventRepository,
    private val productEventPublisher: ProductEventPublisher,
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
                productEventRepository.claim(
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
        val (published, failed) = claimedEvents.partition { claimed ->
            acknowledged(
                claimed = claimed,
                future = futures[claimed.id],
                deadlineNanos = ackDeadlineNanos,
            )
        }
        recordPublished(
            published = published,
            token = token,
        )
        failed.forEach { claimed ->
            recordFailure(
                claimed = claimed,
                token = token,
            )
        }
        return claimedEvents.size
    }

    private fun publishAll(
        claimedEvents: List<ClaimedProductEvent>,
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
                futures[claimed.id] = productEventPublisher.publish(
                    key = claimed.productId.toString(),
                    value = claimed.payload,
                )
            } catch (exception: Exception) {
                log.warn("product event {} publish failed, broker down, rest of batch skipped", claimed.id, exception)
                break
            }
        }
        return futures
    }

    private fun acknowledged(
        claimed: ClaimedProductEvent,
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
            log.warn("product event {} publish failed, retry later", claimed.id, exception)
            return false
        }
    }

    private fun recordPublished(published: List<ClaimedProductEvent>, token: String) {
        if (published.isEmpty()) {
            return
        }
        try {
            transactionTemplate.execute {
                productEventRepository.markPublished(
                    ids = published.map { claimed -> claimed.id },
                    token = token,
                )
            }
        } catch (exception: Exception) {
            log.warn("{} product events record failed, they will be resent after the lease", published.size, exception)
        }
    }

    private fun recordFailure(claimed: ClaimedProductEvent, token: String) {
        if (claimed.attempts + 1 >= ALERT_AFTER) {
            log.error(
                "ALERT product event {} product={} version={} failed {} times; later versions are waiting",
                claimed.id,
                claimed.productId,
                claimed.version,
                claimed.attempts + 1,
            )
        }
        try {
            transactionTemplate.execute {
                productEventRepository.retry(
                    id = claimed.id,
                    token = token,
                    nextAttemptAt = clock.instant().plusSeconds(backoffSeconds(claimed.attempts)),
                )
            }
        } catch (exception: Exception) {
            log.warn("product event {} record failed, lease will expire and it will be resent", claimed.id, exception)
        }
    }

    companion object {
        const val BATCH_SIZE = 200
        const val ALERT_AFTER = 10
        const val PUBLISH_DEADLINE_SECONDS = 5L
        const val ACK_DEADLINE_SECONDS = 5L
    }
}
