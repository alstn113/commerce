package commerce.order.outbox.infra.persistence

import commerce.order.outbox.application.dto.EventRow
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
    private val events: OrderEventJpaRepository,
    private val queries: OrderEventQueryRepository,
    private val entityManager: EntityManager,
    private val json: ObjectMapper,
) : OrderEventRepository {
    override fun record(e: OrderEvent) {
        val payload = mapOf("eventId" to e.eventId, "type" to e.type, "orderId" to e.orderId, "userId" to e.userId,
            "occurredAt" to e.occurredAt.toString(), "data" to e.data)
        entityManager.persist(
            OrderEventEntity(
                eventId = e.eventId,
                orderId = e.orderId,
                userId = e.userId,
                type = e.type,
                payload = json.writeValueAsString(payload),
                status = "PENDING",
                nextAttemptAt = e.occurredAt,
                createdAt = e.occurredAt,
            ),
        )
        entityManager.flush()
    }

    override fun claim(limit: Int, now: Instant, leaseUntil: Instant, token: String): List<EventRow> {
        val expired = events.pickExpiredLeases(now, limit).map { it.toRow() } // 죽은 작업자의 행이 먼저(앞 사건일 수 있음)
        val rows = expired + events.pickDue(now, limit - expired.size).map { it.toRow() }
        if (rows.isNotEmpty()) events.lease(rows.map { it.id }, token, leaseUntil)
        return rows
    }

    override fun markPublished(id: Long, token: String) = queries.markPublished(id, token)

    override fun retry(id: Long, token: String, nextAttemptAt: Instant) = queries.retry(id, token, nextAttemptAt)

    override fun purgePublished(before: Instant) = events.purgePublished(before)
}
