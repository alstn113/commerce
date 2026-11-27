package commerce.order.outbox.infra.persistence.repository

import com.querydsl.jpa.impl.JPAQueryFactory
import commerce.order.common.infra.persistence.executeFresh
import commerce.order.outbox.infra.persistence.entity.QOutboxEntity
import jakarta.persistence.EntityManager
import org.springframework.stereotype.Repository
import java.time.Instant

/** 임대가 아직 내 것(lease_token이 같음)일 때만 결과를 적습니다. */
@Repository
class OutboxQueryRepository(private val queryFactory: JPAQueryFactory, private val entityManager: EntityManager) {
    private val row = QOutboxEntity.outboxEntity

    fun finish(id: Long, token: String, status: String, result: String): Boolean {
        val update =
            queryFactory
                .update(row)
                .set(row.status, status)
                .set(row.attempts, row.attempts.add(1))
                .set(row.lastResult, result)
                .setNull(row.leaseToken)
                .where(row.id.eq(id), row.leaseToken.eq(token))
        return entityManager.executeFresh(update) == 1L
    }

    fun retry(id: Long, token: String, nextAttemptAt: Instant, why: String): Boolean {
        val update =
            queryFactory
                .update(row)
                .set(row.status, "PENDING")
                .set(row.attempts, row.attempts.add(1))
                .set(row.nextAttemptAt, nextAttemptAt)
                .set(row.lastResult, why)
                .setNull(row.leaseToken)
                .where(row.id.eq(id), row.leaseToken.eq(token))
        return entityManager.executeFresh(update) == 1L
    }
}
