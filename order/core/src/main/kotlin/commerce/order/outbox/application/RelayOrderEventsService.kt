package commerce.order.outbox.application

import commerce.order.outbox.application.dto.ClaimedOrderEvent
import commerce.order.outbox.application.port.EventPublishPort
import commerce.order.outbox.application.port.OrderEventRepository
import commerce.order.outbox.domain.backoffSeconds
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
    private val eventPublishPort: EventPublishPort,
    private val clock: Clock,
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
                    leaseUntil = now.plus(LEASE),
                    token = token,
                )
            },
        )
        var brokerDown = false
        val sentEvents = claimedEvents.map { claimed ->
            val published: Result<CompletableFuture<*>> = if (brokerDown) {
                Result.failure(IllegalStateException("skipped: broker down"))
            } else {
                runCatching {
                    eventPublishPort.publish(
                        key = claimed.orderId.toString(),
                        value = claimed.payload,
                    )
                }.onFailure { brokerDown = true }
            }
            claimed to published
        }
        sentEvents.forEach { (claimed, published) ->
            recordPublish(
                claimed = claimed,
                published = published,
                token = token,
            )
        }
        return claimedEvents.size
    }

    private fun recordPublish(
        claimed: ClaimedOrderEvent,
        published: Result<CompletableFuture<*>>,
        token: String,
    ) {
        val acknowledged = published
            .mapCatching { future -> future.get(PUBLISH_TIMEOUT_SECONDS, TimeUnit.SECONDS) }
            .onFailure { exception -> log.warn("event {} publish failed, retry later", claimed.id, exception) }
            .isSuccess
        if (!acknowledged && claimed.attempts + 1 >= ALERT_AFTER) {
            log.error(
                "ALERT event {} order={} failed {} times; later events of this order are waiting",
                claimed.id,
                claimed.orderId,
                claimed.attempts + 1,
            )
        }
        runCatching {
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
        }.onFailure { exception ->
            log.warn("event {} record failed, lease will expire and it will be resent", claimed.id, exception)
        }
    }

    companion object {
        const val BATCH_SIZE = 50
        const val ALERT_AFTER = 10
        const val PUBLISH_TIMEOUT_SECONDS = 5L
    }
}
