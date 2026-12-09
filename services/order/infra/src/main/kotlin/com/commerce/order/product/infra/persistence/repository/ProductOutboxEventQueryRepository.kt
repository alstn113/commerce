package com.commerce.order.product.infra.persistence.repository

import com.commerce.order.product.infra.persistence.entity.ProductEventStatus
import com.commerce.order.product.infra.persistence.entity.QProductOutboxEventEntity
import com.querydsl.jpa.impl.JPAQueryFactory
import org.springframework.stereotype.Repository
import java.time.Instant

@Repository
class ProductOutboxEventQueryRepository(private val queryFactory: JPAQueryFactory) {
    private val event = QProductOutboxEventEntity.productOutboxEventEntity

    fun markPublished(ids: Collection<Long>, token: String) {
        queryFactory
            .update(event)
            .set(event.status, ProductEventStatus.PUBLISHED)
            .set(event.attempts, event.attempts.add(1))
            .setNull(event.leaseToken)
            .where(event.id.`in`(ids), event.leaseToken.eq(token))
            .execute()
    }

    fun retry(id: Long, token: String, nextAttemptAt: Instant) {
        queryFactory
            .update(event)
            .set(event.status, ProductEventStatus.PENDING)
            .set(event.attempts, event.attempts.add(1))
            .set(event.nextAttemptAt, nextAttemptAt)
            .setNull(event.leaseToken)
            .where(event.id.eq(id), event.leaseToken.eq(token))
            .execute()
    }
}
