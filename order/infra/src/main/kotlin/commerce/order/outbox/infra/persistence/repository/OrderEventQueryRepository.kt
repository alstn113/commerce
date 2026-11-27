package commerce.order.outbox.infra.persistence.repository

import com.querydsl.jpa.impl.JPAQueryFactory
import commerce.order.common.infra.persistence.executeFresh
import commerce.order.outbox.infra.persistence.entity.QOrderEventEntity
import jakarta.persistence.EntityManager
import org.springframework.stereotype.Repository
import java.time.Instant

@Repository
class OrderEventQueryRepository(
    private val queryFactory: JPAQueryFactory,
    private val entityManager: EntityManager,
) {
    private val event = QOrderEventEntity.orderEventEntity

    fun markPublished(
        id: Long,
        token: String,
    ) {
        val update =
            queryFactory
                .update(event)
                .set(event.status, PUBLISHED)
                .set(event.attempts, event.attempts.add(1))
                .setNull(event.leaseToken)
                .where(event.id.eq(id), event.leaseToken.eq(token))
        entityManager.executeFresh(update)
    }

    fun retry(
        id: Long,
        token: String,
        nextAttemptAt: Instant,
    ) {
        val update =
            queryFactory
                .update(event)
                .set(event.status, PENDING)
                .set(event.attempts, event.attempts.add(1))
                .set(event.nextAttemptAt, nextAttemptAt)
                .setNull(event.leaseToken)
                .where(event.id.eq(id), event.leaseToken.eq(token))
        entityManager.executeFresh(update)
    }

    companion object {
        const val PUBLISHED = "PUBLISHED"
        const val PENDING = "PENDING"
    }
}
