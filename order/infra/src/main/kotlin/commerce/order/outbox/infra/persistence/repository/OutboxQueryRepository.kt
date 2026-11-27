package commerce.order.outbox.infra.persistence.repository

import com.querydsl.jpa.impl.JPAQueryFactory
import commerce.order.outbox.infra.persistence.entity.OutboxStatus
import commerce.order.outbox.infra.persistence.entity.QOutboxEntity
import org.springframework.stereotype.Repository
import java.time.Instant

@Repository
class OutboxQueryRepository(private val queryFactory: JPAQueryFactory) {
    private val entry = QOutboxEntity.outboxEntity

    fun finish(
        id: Long,
        token: String,
        status: OutboxStatus,
        result: String,
    ): Boolean {
        val updated = queryFactory
            .update(entry)
            .set(entry.status, status)
            .set(entry.attempts, entry.attempts.add(1))
            .set(entry.lastResult, result)
            .setNull(entry.leaseToken)
            .where(entry.id.eq(id), entry.leaseToken.eq(token))
            .execute()
        return updated == 1L
    }

    fun retry(
        id: Long,
        token: String,
        nextAttemptAt: Instant,
        why: String,
        countAttempt: Boolean,
    ): Boolean {
        val attemptsAdded = if (countAttempt) {
            1
        } else {
            0
        }
        val updated = queryFactory
            .update(entry)
            .set(entry.status, OutboxStatus.PENDING)
            .set(entry.attempts, entry.attempts.add(attemptsAdded))
            .set(entry.nextAttemptAt, nextAttemptAt)
            .set(entry.lastResult, why)
            .setNull(entry.leaseToken)
            .where(entry.id.eq(id), entry.leaseToken.eq(token))
            .execute()
        return updated == 1L
    }
}
