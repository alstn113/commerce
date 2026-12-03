package com.commerce.order.outbox.application

import com.commerce.order.outbox.application.dto.ClaimedOrderEvent
import com.commerce.order.outbox.domain.backoffSeconds
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.util.UUID

@Service
class RelayOrderEventsService(
    private val orderEventRepository: OrderEventRepository,
    private val eventPublisher: EventPublisher,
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
                orderEventRepository.claim(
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
            publish = { claimed -> eventPublisher.publish(key = claimed.orderId.toString(), value = claimed.payload) },
        )
        val ackDeadlineNanos = relayPublishHandler.ackDeadlineNanos()
        claimedEvents.forEach { claimed ->
            recordPublish(
                claimed = claimed,
                acknowledged = relayPublishHandler.acknowledged(
                    eventName = EVENT_NAME,
                    id = claimed.id,
                    future = futures[claimed.id],
                    deadlineNanos = ackDeadlineNanos,
                ),
                token = token,
            )
        }
        return claimedEvents.size
    }

    private fun recordPublish(claimed: ClaimedOrderEvent, acknowledged: Boolean, token: String) {
        if (!acknowledged && claimed.attempts + 1 >= RelayPublishHandler.ALERT_AFTER) {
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
        private const val EVENT_NAME = "event"
    }
}
