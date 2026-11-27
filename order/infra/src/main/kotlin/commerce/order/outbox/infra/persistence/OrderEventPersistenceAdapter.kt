package commerce.order.outbox.infra.persistence

import commerce.order.outbox.application.dto.ClaimedOrderEvent
import commerce.order.outbox.application.dto.OrderEvent
import commerce.order.outbox.application.port.OrderEventRepository
import commerce.order.outbox.infra.persistence.entity.OrderEventEntity
import commerce.order.outbox.infra.persistence.repository.OrderEventJpaRepository
import commerce.order.outbox.infra.persistence.repository.OrderEventQueryRepository
import jakarta.persistence.EntityManager
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import tools.jackson.databind.ObjectMapper
import java.time.Instant

@Repository
@Transactional
class OrderEventPersistenceAdapter(
    private val orderEventJpaRepository: OrderEventJpaRepository,
    private val orderEventQueryRepository: OrderEventQueryRepository,
    private val entityManager: EntityManager,
    private val objectMapper: ObjectMapper,
) : OrderEventRepository {
    override fun record(event: OrderEvent) {
        val payload = mapOf(
            "eventId" to event.eventId,
            "type" to event.type,
            "orderId" to event.orderId,
            "userId" to event.userId,
            "occurredAt" to event.occurredAt.toString(),
            "data" to event.data,
        )
        entityManager.persist(
            OrderEventEntity(
                eventId = event.eventId,
                orderId = event.orderId,
                userId = event.userId,
                type = event.type,
                payload = objectMapper.writeValueAsString(payload),
                status = PENDING,
                nextAttemptAt = event.occurredAt,
                createdAt = event.occurredAt,
            ),
        )
        entityManager.flush()
    }

    override fun claim(
        limit: Int,
        now: Instant,
        leaseUntil: Instant,
        token: String,
    ): List<ClaimedOrderEvent> {
        val expired = orderEventJpaRepository
            .pickExpiredLeases(
                now = now,
                limit = limit,
            ).map { entity -> entity.toClaimed() }
        val due = orderEventJpaRepository
            .pickDue(
                now = now,
                limit = limit - expired.size,
            ).map { entity -> entity.toClaimed() }
        val claimed = expired + due
        if (claimed.isNotEmpty()) {
            orderEventJpaRepository.lease(
                ids = claimed.map { event -> event.id },
                token = token,
                until = leaseUntil,
            )
        }
        return claimed
    }

    override fun markPublished(
        id: Long,
        token: String,
    ) {
        orderEventQueryRepository.markPublished(
            id = id,
            token = token,
        )
    }

    override fun retry(
        id: Long,
        token: String,
        nextAttemptAt: Instant,
    ) {
        orderEventQueryRepository.retry(
            id = id,
            token = token,
            nextAttemptAt = nextAttemptAt,
        )
    }

    override fun purgePublished(before: Instant): Int {
        return orderEventJpaRepository.purgePublished(before)
    }

    companion object {
        const val PENDING = "PENDING"
    }
}
