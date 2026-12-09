package com.commerce.order.outbox.infra.persistence

import com.commerce.order.outbox.application.OrderEventRepository
import com.commerce.order.outbox.application.OrderEventStored
import com.commerce.order.outbox.application.dto.ClaimedOrderEvent
import com.commerce.order.outbox.domain.event.OrderEvent
import com.commerce.order.outbox.infra.kafka.dto.OrderEventMessage
import com.commerce.order.outbox.infra.persistence.entity.OrderEventStatus
import com.commerce.order.outbox.infra.persistence.entity.OrderEventType
import com.commerce.order.outbox.infra.persistence.entity.OrderOutboxEventEntity
import com.commerce.order.outbox.infra.persistence.repository.OrderOutboxEventJpaRepository
import com.commerce.order.outbox.infra.persistence.repository.OrderOutboxEventQueryRepository
import jakarta.persistence.EntityManager
import org.springframework.context.ApplicationEventPublisher
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import tools.jackson.databind.ObjectMapper
import tools.jackson.databind.SerializationFeature
import java.time.Instant
import java.util.UUID

@Repository
@Transactional
class OrderOutboxEventPersistenceAdapter(
    private val orderOutboxEventJpaRepository: OrderOutboxEventJpaRepository,
    private val orderOutboxEventQueryRepository: OrderOutboxEventQueryRepository,
    private val entityManager: EntityManager,
    private val objectMapper: ObjectMapper,
    private val applicationEventPublisher: ApplicationEventPublisher,
) : OrderEventRepository {
    override fun record(
        orderId: Long,
        userId: Long,
        event: OrderEvent,
        occurredAt: Instant,
    ) {
        val message = OrderEventMessage(
            eventId = UUID.randomUUID().toString(),
            type = OrderEventType.from(event),
            orderId = orderId,
            userId = userId,
            occurredAt = occurredAt,
            data = event,
        )
        entityManager.persist(
            OrderOutboxEventEntity(
                eventId = message.eventId,
                orderId = orderId,
                userId = userId,
                type = message.type,
                payload = objectMapper
                    .writer()
                    .without(SerializationFeature.FAIL_ON_EMPTY_BEANS)
                    .writeValueAsString(message),
                status = OrderEventStatus.PENDING,
                nextAttemptAt = occurredAt,
                createdAt = occurredAt,
            ),
        )
        entityManager.flush()
        applicationEventPublisher.publishEvent(OrderEventStored())
    }

    override fun claim(
        limit: Int,
        now: Instant,
        leaseUntil: Instant,
        token: String,
    ): List<ClaimedOrderEvent> {
        val expired = orderOutboxEventJpaRepository
            .pickExpiredLeases(
                now = now,
                limit = limit,
            ).map { entity -> entity.toClaimed() }
        val due = orderOutboxEventJpaRepository
            .pickDue(
                now = now,
                limit = limit - expired.size,
            ).map { entity -> entity.toClaimed() }
        val claimed = expired + due
        if (claimed.isNotEmpty()) {
            orderOutboxEventJpaRepository.lease(
                ids = claimed.map { event -> event.id },
                token = token,
                until = leaseUntil,
            )
        }
        return claimed
    }

    override fun markPublished(id: Long, token: String) {
        orderOutboxEventQueryRepository.markPublished(
            id = id,
            token = token,
        )
    }

    override fun retry(id: Long, token: String, nextAttemptAt: Instant) {
        orderOutboxEventQueryRepository.retry(
            id = id,
            token = token,
            nextAttemptAt = nextAttemptAt,
        )
    }

    override fun purgePublished(before: Instant, limit: Int): Int {
        return orderOutboxEventJpaRepository.purgePublished(
            before = before,
            limit = limit,
        )
    }
}
