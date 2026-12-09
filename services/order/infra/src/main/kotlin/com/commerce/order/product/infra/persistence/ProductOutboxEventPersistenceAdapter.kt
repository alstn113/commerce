package com.commerce.order.product.infra.persistence

import com.commerce.order.product.application.ProductEventRepository
import com.commerce.order.product.application.ProductEventStored
import com.commerce.order.product.application.dto.ClaimedProductEvent
import com.commerce.order.product.domain.event.ProductEvent
import com.commerce.order.product.infra.kafka.dto.ProductEventMessage
import com.commerce.order.product.infra.persistence.entity.ProductEventStatus
import com.commerce.order.product.infra.persistence.entity.ProductOutboxEventEntity
import com.commerce.order.product.infra.persistence.repository.ProductOutboxEventJpaRepository
import com.commerce.order.product.infra.persistence.repository.ProductOutboxEventQueryRepository
import jakarta.persistence.EntityManager
import org.springframework.context.ApplicationEventPublisher
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import tools.jackson.databind.ObjectMapper
import java.time.Instant
import java.util.UUID

@Repository
@Transactional
class ProductOutboxEventPersistenceAdapter(
    private val productOutboxEventJpaRepository: ProductOutboxEventJpaRepository,
    private val productOutboxEventQueryRepository: ProductOutboxEventQueryRepository,
    private val entityManager: EntityManager,
    private val objectMapper: ObjectMapper,
    private val applicationEventPublisher: ApplicationEventPublisher,
) : ProductEventRepository {
    override fun record(event: ProductEvent, occurredAt: Instant) {
        val message = ProductEventMessage.of(
            eventId = UUID.randomUUID().toString(),
            event = event,
            occurredAt = occurredAt,
        )
        entityManager.persist(
            ProductOutboxEventEntity(
                eventId = message.eventId,
                productId = message.productId,
                version = message.version,
                type = message.type,
                payload = objectMapper.writeValueAsString(message),
                status = ProductEventStatus.PENDING,
                nextAttemptAt = occurredAt,
                createdAt = occurredAt,
            ),
        )
        entityManager.flush()
        applicationEventPublisher.publishEvent(ProductEventStored())
    }

    override fun claim(
        limit: Int,
        now: Instant,
        leaseUntil: Instant,
        token: String,
    ): List<ClaimedProductEvent> {
        val expired = productOutboxEventJpaRepository
            .pickExpiredLeases(
                now = now,
                limit = limit,
            ).map { entity -> entity.toClaimed() }
        val due = productOutboxEventJpaRepository
            .pickDue(
                now = now,
                limit = limit - expired.size,
            ).map { entity -> entity.toClaimed() }
        val claimed = expired + due
        if (claimed.isNotEmpty()) {
            productOutboxEventJpaRepository.lease(
                ids = claimed.map { event -> event.id },
                token = token,
                until = leaseUntil,
            )
        }
        return claimed
    }

    override fun markPublished(ids: Collection<Long>, token: String) {
        productOutboxEventQueryRepository.markPublished(
            ids = ids,
            token = token,
        )
    }

    override fun retry(id: Long, token: String, nextAttemptAt: Instant) {
        productOutboxEventQueryRepository.retry(
            id = id,
            token = token,
            nextAttemptAt = nextAttemptAt,
        )
    }

    override fun purgePublished(before: Instant): Int {
        return productOutboxEventJpaRepository.purgePublished(before)
    }
}
