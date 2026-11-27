package com.daon.commerce.order.product.infra.persistence.repository

import com.daon.commerce.order.product.infra.persistence.entity.ProductEventStatus
import com.daon.commerce.order.product.infra.persistence.entity.QProductEventEntity
import com.querydsl.jpa.impl.JPAQueryFactory
import org.springframework.stereotype.Repository
import java.time.Instant

@Repository
class ProductEventQueryRepository(private val queryFactory: JPAQueryFactory) {
    private val event = QProductEventEntity.productEventEntity

    fun markPublished(
        ids: Collection<Long>,
        token: String,
    ) {
        queryFactory
            .update(event)
            .set(event.status, ProductEventStatus.PUBLISHED)
            .set(event.attempts, event.attempts.add(1))
            .setNull(event.leaseToken)
            .where(event.id.`in`(ids), event.leaseToken.eq(token))
            .execute()
    }

    fun retry(
        id: Long,
        token: String,
        nextAttemptAt: Instant,
    ) {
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
