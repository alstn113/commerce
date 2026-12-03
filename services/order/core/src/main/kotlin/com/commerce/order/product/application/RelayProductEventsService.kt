package com.commerce.order.product.application

import com.commerce.order.outbox.application.RelayPolicy
import com.commerce.order.outbox.application.RelayPublishHandler
import com.commerce.order.outbox.domain.backoffSeconds
import com.commerce.order.product.application.dto.ClaimedProductEvent
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.util.UUID

@Service
class RelayProductEventsService(
    private val productEventRepository: ProductEventRepository,
    private val productEventPublisher: ProductEventPublisher,
    private val clock: Clock,
    private val relayPolicy: RelayPolicy,
    private val relayPublishHandler: RelayPublishHandler,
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
        val futures = relayPublishHandler.publishAll(
            eventName = EVENT_NAME,
            claimedEvents = claimedEvents,
            idOf = { claimed -> claimed.id },
            publish = { claimed ->
                productEventPublisher.publish(key = claimed.productId.toString(), value = claimed.payload)
            },
        )
        val ackDeadlineNanos = relayPublishHandler.ackDeadlineNanos()
        val (published, failed) = claimedEvents.partition { claimed ->
            relayPublishHandler.acknowledged(
                eventName = EVENT_NAME,
                id = claimed.id,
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
        if (claimed.attempts + 1 >= RelayPublishHandler.ALERT_AFTER) {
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
        private const val EVENT_NAME = "product event"
    }
}
