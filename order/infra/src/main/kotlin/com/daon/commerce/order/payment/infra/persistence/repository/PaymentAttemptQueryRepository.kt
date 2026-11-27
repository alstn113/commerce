package com.daon.commerce.order.payment.infra.persistence.repository

import com.daon.commerce.order.ordering.infra.persistence.entity.QOrderEntity
import com.daon.commerce.order.ordering.infra.persistence.entity.QOrderUnitEntity
import com.daon.commerce.order.payment.domain.AttemptStatus
import com.daon.commerce.order.payment.domain.InternalPayment
import com.daon.commerce.order.payment.infra.persistence.entity.QPaymentAttemptEntity
import com.querydsl.core.Tuple
import com.querydsl.core.types.Expression
import com.querydsl.core.types.dsl.BooleanExpression
import com.querydsl.jpa.JPAExpressions
import com.querydsl.jpa.impl.JPAQueryFactory
import org.springframework.stereotype.Repository
import java.time.Instant

@Repository
class PaymentAttemptQueryRepository(private val queryFactory: JPAQueryFactory) {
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
                .set(attempt.status, to)
                .set(attempt.updatedAt, now)
                .where(attempt.id.eq(id), attempt.status.`in`(from))
        return update.execute() == 1L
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
                .set(attempt.status, AttemptStatus.READY)
                .set(attempt.discount, discount)
                .set(attempt.amount, amount)
                .set(attempt.updatedAt, now)
                .where(attempt.id.eq(id), attempt.status.eq(AttemptStatus.RESERVING))
        return update.execute() == 1L
    }

    fun revertUnsent(
        id: String,
        untouchedBefore: Instant,
        now: Instant,
    ): Boolean {
        val update =
            queryFactory
                .update(attempt)
                .set(attempt.status, AttemptStatus.READY)
                .set(attempt.updatedAt, now)
                .where(
                    attempt.id.eq(id),
                    attempt.status.eq(AttemptStatus.PAYING),
                    attempt.updatedAt.lt(untouchedBefore),
                )
        return update.execute() == 1L
    }

    fun approve(
        id: String,
        from: AttemptStatus,
        now: Instant,
    ): Boolean {
        val update =
            queryFactory
                .update(attempt)
                .set(attempt.status, AttemptStatus.APPROVED)
                .set(attempt.approvedAt, now)
                .set(attempt.updatedAt, now)
                .where(attempt.id.eq(id), attempt.status.eq(from))
        return update.execute() == 1L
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
                .set(attempt.status, to)
                .set(attempt.updatedAt, now)
                .where(attempt.usageId.eq(usageId), attempt.status.eq(from))
        update.execute()
    }

    fun ledgers(ids: Collection<String>): List<InternalPayment> {
        val canceledSum = canceledPaid(unit.canceledAt.isNotNull)
        return queryFactory
            .select(attempt.id, attempt.status, attempt.approvedAt, attempt.amount, canceledSum)
            .from(attempt)
            .where(attempt.id.`in`(ids))
            .fetch()
            .map { tuple -> tuple.toInternalPayment(canceledSum) }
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

    private fun Tuple.toInternalPayment(canceledSum: Expression<Long>): InternalPayment {
        return InternalPayment(
            attemptId = checkNotNull(get(attempt.id)),
            status = checkNotNull(get(attempt.status)),
            approvedAt = get(attempt.approvedAt),
            amount = get(attempt.amount),
            canceledAmount = get(canceledSum) ?: 0L,
        )
    }
}
