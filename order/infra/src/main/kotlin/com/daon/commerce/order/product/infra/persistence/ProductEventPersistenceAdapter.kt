package com.daon.commerce.order.product.infra.persistence

import com.daon.commerce.order.product.application.dto.ClaimedProductEvent
import com.daon.commerce.order.product.application.port.ProductEventRepository
import com.daon.commerce.order.product.domain.event.ProductEvent
import com.daon.commerce.order.product.infra.kafka.dto.ProductEventMessage
import com.daon.commerce.order.product.infra.persistence.entity.ProductEventEntity
import com.daon.commerce.order.product.infra.persistence.entity.ProductEventStatus
import com.daon.commerce.order.product.infra.persistence.entity.ProductEventType
import com.daon.commerce.order.product.infra.persistence.repository.ProductEventJpaRepository
import com.daon.commerce.order.product.infra.persistence.repository.ProductEventQueryRepository
import jakarta.persistence.EntityManager
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import tools.jackson.databind.ObjectMapper
import java.time.Instant
import java.util.UUID

@Repository
@Transactional
class ProductEventPersistenceAdapter(
    private val productEventJpaRepository: ProductEventJpaRepository,
    private val productEventQueryRepository: ProductEventQueryRepository,
    private val entityManager: EntityManager,
    private val objectMapper: ObjectMapper,
) : ProductEventRepository {
    override fun record(
        event: ProductEvent,
        occurredAt: Instant,
    ) {
        val message = ProductEventMessage.of(
            eventId = UUID.randomUUID().toString(),
            event = event,
            occurredAt = occurredAt,
        )
        entityManager.persist(
            ProductEventEntity(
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
    }

    override fun claim(
        limit: Int,
        now: Instant,
        leaseUntil: Instant,
        token: String,
    ): List<ClaimedProductEvent> {
        val expired = productEventJpaRepository
            .pickExpiredLeases(
                now = now,
                limit = limit,
            ).map { entity -> entity.toClaimed() }
        val due = productEventJpaRepository
            .pickDue(
                now = now,
                limit = limit - expired.size,
            ).map { entity -> entity.toClaimed() }
        val claimed = expired + due
        if (claimed.isNotEmpty()) {
            productEventJpaRepository.lease(
                ids = claimed.map { event -> event.id },
                token = token,
                until = leaseUntil,
            )
        }
        return claimed
    }

    override fun markPublished(
        ids: Collection<Long>,
        token: String,
    ) {
        productEventQueryRepository.markPublished(
            ids = ids,
            token = token,
        )
    }

    override fun retry(
        id: Long,
        token: String,
        nextAttemptAt: Instant,
    ) {
        productEventQueryRepository.retry(
            id = id,
            token = token,
            nextAttemptAt = nextAttemptAt,
        )
    }

    override fun purgePublished(before: Instant): Int {
        return productEventJpaRepository.purgePublished(before)
    }
}
