package commerce.order.outbox.infra.persistence.repository

import com.querydsl.jpa.impl.JPAQueryFactory
import commerce.order.common.infra.persistence.executeFresh
import commerce.order.outbox.infra.persistence.entity.QOutboxEntity
import jakarta.persistence.EntityManager
import org.springframework.stereotype.Repository
import java.time.Instant

@Repository
class OutboxQueryRepository(
    private val queryFactory: JPAQueryFactory,
    private val entityManager: EntityManager,
) {
    private val entry = QOutboxEntity.outboxEntity

    fun finish(
        id: Long,
        token: String,
        status: String,
        result: String,
    ): Boolean {
        val update =
            queryFactory
                .update(entry)
                .set(entry.status, status)
                .set(entry.attempts, entry.attempts.add(1))
                .set(entry.lastResult, result)
                .setNull(entry.leaseToken)
                .where(entry.id.eq(id), entry.leaseToken.eq(token))
        return entityManager.executeFresh(update) == 1L
    }

    fun postpone(
        id: Long,
        token: String,
        nextAttemptAt: Instant,
        why: String,
    ): Boolean {
        val update =
            queryFactory
                .update(entry)
                .set(entry.status, PENDING)
                .set(entry.nextAttemptAt, nextAttemptAt)
                .set(entry.lastResult, why)
                .setNull(entry.leaseToken)
                .where(entry.id.eq(id), entry.leaseToken.eq(token))
        return entityManager.executeFresh(update) == 1L
    }

    fun retry(
        id: Long,
        token: String,
        nextAttemptAt: Instant,
        why: String,
    ): Boolean {
        val update =
            queryFactory
                .update(entry)
                .set(entry.status, PENDING)
                .set(entry.attempts, entry.attempts.add(1))
                .set(entry.nextAttemptAt, nextAttemptAt)
                .set(entry.lastResult, why)
                .setNull(entry.leaseToken)
                .where(entry.id.eq(id), entry.leaseToken.eq(token))
        return entityManager.executeFresh(update) == 1L
    }

    companion object {
        const val PENDING = "PENDING"
    }
}
