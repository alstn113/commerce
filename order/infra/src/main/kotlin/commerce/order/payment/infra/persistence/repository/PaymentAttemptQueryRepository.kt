package commerce.order.payment.infra.persistence.repository

import com.querydsl.core.Tuple
import com.querydsl.core.types.dsl.BooleanExpression
import com.querydsl.jpa.JPAExpressions
import com.querydsl.jpa.impl.JPAQueryFactory
import commerce.order.common.infra.persistence.executeFresh
import commerce.order.order.infra.persistence.entity.QOrderEntity
import commerce.order.order.infra.persistence.entity.QOrderUnitEntity
import commerce.order.payment.domain.AttemptStatus
import commerce.order.payment.infra.persistence.entity.QPaymentAttemptEntity
import commerce.order.reconciliation.domain.OurPayment
import jakarta.persistence.EntityManager
import org.springframework.stereotype.Repository
import java.time.Instant

@Repository
class PaymentAttemptQueryRepository(private val queryFactory: JPAQueryFactory, private val entityManager: EntityManager) {
    private val attempt = QPaymentAttemptEntity.paymentAttemptEntity
    private val order = QOrderEntity.orderEntity
    private val unit = QOrderUnitEntity.orderUnitEntity

    fun move(id: String, from: Set<AttemptStatus>, to: AttemptStatus, now: Instant): Boolean {
        val update =
            queryFactory
                .update(attempt)
                .set(attempt.status, to.name)
                .set(attempt.updatedAt, now)
                .where(attempt.id.eq(id), attempt.status.`in`(from.map { it.name }))
        return entityManager.executeFresh(update) == 1L
    }

    fun ready(id: String, discount: Long, amount: Long, now: Instant): Boolean {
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

    fun approve(id: String, from: AttemptStatus, now: Instant): Boolean {
        val update =
            queryFactory
                .update(attempt)
                .set(attempt.status, AttemptStatus.APPROVED.name)
                .set(attempt.approvedAt, now)
                .set(attempt.updatedAt, now)
                .where(attempt.id.eq(id), attempt.status.eq(from.name))
        return entityManager.executeFresh(update) == 1L
    }

    fun moveByUsage(usageId: String, from: AttemptStatus, to: AttemptStatus, now: Instant) {
        val update =
            queryFactory
                .update(attempt)
                .set(attempt.status, to.name)
                .set(attempt.updatedAt, now)
                .where(attempt.usageId.eq(usageId), attempt.status.eq(from.name))
        entityManager.executeFresh(update)
    }

    // 취소 누계 = 이 시도로 결제한 주문의 취소된 수량 실결제액 합
    fun ledgers(ids: Collection<String>): List<OurPayment> {
        val canceledSum = canceledPaid(unit.canceledAt.isNotNull)
        return queryFactory
            .select(attempt.id, attempt.status, attempt.approvedAt, attempt.amount, canceledSum)
            .from(attempt)
            .where(attempt.id.`in`(ids))
            .fetch()
            .map { it.toOurPayment(canceledSum) }
    }

    fun canceledBetween(from: Instant, to: Instant): List<String> =
        queryFactory
            .select(order.activeAttemptId)
            .distinct()
            .from(unit)
            .join(order)
            .on(order.id.eq(unit.orderId))
            .where(unit.canceledAt.goe(from), unit.canceledAt.lt(to), order.activeAttemptId.isNotNull)
            .fetch()
            .filterNotNull()

    /** 그날 승인했으면 승인액, 그날 취소한 실결제액을 뺌. 시도가 없으면 0. */
    fun netBetween(id: String, from: Instant, to: Instant): Long {
        val canceledSum = canceledPaid(unit.canceledAt.goe(from).and(unit.canceledAt.lt(to)))
        val row =
            queryFactory
                .select(attempt.approvedAt, attempt.amount, canceledSum)
                .from(attempt)
                .where(attempt.id.eq(id))
                .fetchOne() ?: return 0L
        val approvedAt = row.get(attempt.approvedAt)
        val approved = if (approvedAt != null && !approvedAt.isBefore(from) && approvedAt.isBefore(to)) row.get(attempt.amount) ?: return 0L else 0L
        return approved - (row.get(canceledSum) ?: 0L)
    }

    private fun canceledPaid(canceled: BooleanExpression) =
        JPAExpressions
            .select(unit.paid.sumLong())
            .from(order, unit)
            .where(unit.orderId.eq(order.id), order.activeAttemptId.eq(attempt.id), canceled)

    private fun Tuple.toOurPayment(canceledSum: com.querydsl.core.types.Expression<Long>) =
        OurPayment(
            checkNotNull(get(attempt.id)),
            AttemptStatus.valueOf(checkNotNull(get(attempt.status))),
            get(attempt.approvedAt),
            get(attempt.amount),
            get(canceledSum) ?: 0L,
        )
}
