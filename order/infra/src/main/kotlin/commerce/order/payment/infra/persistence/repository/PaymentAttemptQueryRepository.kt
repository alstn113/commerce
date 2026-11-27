package commerce.order.payment.infra.persistence.repository

import com.querydsl.core.Tuple
import com.querydsl.core.types.Expression
import com.querydsl.core.types.dsl.BooleanExpression
import com.querydsl.jpa.JPAExpressions
import com.querydsl.jpa.impl.JPAQueryFactory
import commerce.order.common.infra.persistence.executeFresh
import commerce.order.order.infra.persistence.entity.QOrderEntity
import commerce.order.order.infra.persistence.entity.QOrderUnitEntity
import commerce.order.payment.domain.AttemptStatus
import commerce.order.payment.domain.OurPayment
import commerce.order.payment.infra.persistence.entity.QPaymentAttemptEntity
import jakarta.persistence.EntityManager
import org.springframework.stereotype.Repository
import java.time.Instant

@Repository
class PaymentAttemptQueryRepository(
    private val queryFactory: JPAQueryFactory,
    private val entityManager: EntityManager,
) {
    private val attempt = QPaymentAttemptEntity.paymentAttemptEntity
    private val order = QOrderEntity.orderEntity
    private val unit = QOrderUnitEntity.orderUnitEntity

    fun move(
        id: String,
        from: Set<AttemptStatus>,
        to: AttemptStatus,
        now: Instant,
    ): Boolean {
        val update =
            queryFactory
                .update(attempt)
                .set(attempt.status, to.name)
                .set(attempt.updatedAt, now)
                .where(attempt.id.eq(id), attempt.status.`in`(from.map { status -> status.name }))
        return entityManager.executeFresh(update) == 1L
    }

    fun ready(
        id: String,
        discount: Long,
        amount: Long,
        now: Instant,
    ): Boolean {
        val update =
            queryFactory
                .update(attempt)
                .set(attempt.status, AttemptStatus.READY.name)
                .set(attempt.discount, discount)
                .set(attempt.amount, amount)
                .set(attempt.updatedAt, now)
                .where(attempt.id.eq(id), attempt.status.eq(AttemptStatus.RESERVING.name))
        return entityManager.executeFresh(update) == 1L
    }

    fun revertUnsent(
        id: String,
        untouchedBefore: Instant,
        now: Instant,
    ): Boolean {
        val update =
            queryFactory
                .update(attempt)
                .set(attempt.status, AttemptStatus.READY.name)
                .set(attempt.updatedAt, now)
                .where(
                    attempt.id.eq(id),
                    attempt.status.eq(AttemptStatus.PAYING.name),
                    attempt.updatedAt.lt(untouchedBefore),
                )
        return entityManager.executeFresh(update) == 1L
    }

    fun approve(
        id: String,
        from: AttemptStatus,
        now: Instant,
    ): Boolean {
        val update =
            queryFactory
                .update(attempt)
                .set(attempt.status, AttemptStatus.APPROVED.name)
                .set(attempt.approvedAt, now)
                .set(attempt.updatedAt, now)
                .where(attempt.id.eq(id), attempt.status.eq(from.name))
        return entityManager.executeFresh(update) == 1L
    }

    fun moveByUsage(
        usageId: String,
        from: AttemptStatus,
        to: AttemptStatus,
        now: Instant,
    ) {
        val update =
            queryFactory
                .update(attempt)
                .set(attempt.status, to.name)
                .set(attempt.updatedAt, now)
                .where(attempt.usageId.eq(usageId), attempt.status.eq(from.name))
        entityManager.executeFresh(update)
    }

    fun ledgers(ids: Collection<String>): List<OurPayment> {
        val canceledSum = canceledPaid(unit.canceledAt.isNotNull)
        return queryFactory
            .select(attempt.id, attempt.status, attempt.approvedAt, attempt.amount, canceledSum)
            .from(attempt)
            .where(attempt.id.`in`(ids))
            .fetch()
            .map { tuple -> tuple.toOurPayment(canceledSum) }
    }

    fun canceledBetween(
        from: Instant,
        to: Instant,
    ): List<String> {
        return queryFactory
            .select(order.activeAttemptId)
            .distinct()
            .from(unit)
            .join(order)
            .on(order.id.eq(unit.orderId))
            .where(unit.canceledAt.goe(from), unit.canceledAt.lt(to), order.activeAttemptId.isNotNull)
            .fetch()
            .filterNotNull()
    }

    fun netBetween(
        id: String,
        from: Instant,
        to: Instant,
    ): Long {
        val canceledSum = canceledPaid(unit.canceledAt.goe(from).and(unit.canceledAt.lt(to)))
        val tuple =
            queryFactory
                .select(attempt.approvedAt, attempt.amount, canceledSum)
                .from(attempt)
                .where(attempt.id.eq(id))
                .fetchOne() ?: return 0L
        val approvedAt = tuple.get(attempt.approvedAt)
        val approvedInWindow = approvedAt != null && !approvedAt.isBefore(from) && approvedAt.isBefore(to)
        val approved = if (approvedInWindow) {
            tuple.get(attempt.amount) ?: return 0L
        } else {
            0L
        }
        return approved - (tuple.get(canceledSum) ?: 0L)
    }

    private fun canceledPaid(canceled: BooleanExpression): Expression<Long> {
        return JPAExpressions
            .select(unit.paid.sumLong())
            .from(order, unit)
            .where(unit.orderId.eq(order.id), order.activeAttemptId.eq(attempt.id), canceled)
    }

    private fun Tuple.toOurPayment(canceledSum: Expression<Long>): OurPayment {
        return OurPayment(
            attemptId = checkNotNull(get(attempt.id)),
            status = AttemptStatus.valueOf(checkNotNull(get(attempt.status))),
            approvedAt = get(attempt.approvedAt),
            amount = get(attempt.amount),
            canceledAmount = get(canceledSum) ?: 0L,
        )
    }
}
