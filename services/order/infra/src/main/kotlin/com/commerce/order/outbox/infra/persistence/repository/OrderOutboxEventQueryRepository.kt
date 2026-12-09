package com.commerce.order.outbox.infra.persistence.repository

import com.commerce.order.outbox.infra.persistence.entity.OrderEventStatus
import com.commerce.order.outbox.infra.persistence.entity.QOrderOutboxEventEntity
import com.querydsl.jpa.impl.JPAQueryFactory
import org.springframework.stereotype.Repository
import java.time.Instant

@Repository
class OrderOutboxEventQueryRepository(private val queryFactory: JPAQueryFactory) {
    private val event = QOrderOutboxEventEntity.orderOutboxEventEntity

    fun markPublished(id: Long, token: String) {
        queryFactory
            .update(event)
            .set(event.status, OrderEventStatus.PUBLISHED)
            .set(event.attempts, event.attempts.add(1))
            .setNull(event.leaseToken)
            .where(event.id.eq(id), event.leaseToken.eq(token))
            .execute()
    }

    fun retry(id: Long, token: String, nextAttemptAt: Instant) {
        queryFactory
            .update(event)
            .set(event.status, OrderEventStatus.PENDING)
            .set(event.attempts, event.attempts.add(1))
            .set(event.nextAttemptAt, nextAttemptAt)
            .setNull(event.leaseToken)
            .where(event.id.eq(id), event.leaseToken.eq(token))
            .execute()
    }
}
