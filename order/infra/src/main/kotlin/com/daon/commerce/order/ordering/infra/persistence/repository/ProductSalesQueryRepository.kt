package com.daon.commerce.order.ordering.infra.persistence.repository

import com.daon.commerce.order.ordering.application.ProductSalesPolicy
import com.daon.commerce.order.ordering.application.dto.ProductSaleResult
import com.daon.commerce.order.ordering.domain.OrderStatus
import com.daon.commerce.order.ordering.domain.ProductSalesCursor
import com.daon.commerce.order.ordering.infra.persistence.entity.QOrderEntity
import com.daon.commerce.order.ordering.infra.persistence.entity.QOrderUnitEntity
import com.daon.commerce.order.payment.infra.persistence.entity.QPaymentAttemptEntity
import com.querydsl.core.Tuple
import com.querydsl.core.types.dsl.NumberExpression
import com.querydsl.jpa.impl.JPAQuery
import com.querydsl.jpa.impl.JPAQueryFactory
import org.springframework.stereotype.Repository
import java.time.Instant

@Repository
class ProductSalesQueryRepository(
    private val queryFactory: JPAQueryFactory,
    private val productSalesPolicy: ProductSalesPolicy,
) {
    private val attempt = QPaymentAttemptEntity.paymentAttemptEntity
    private val order = QOrderEntity.orderEntity
    private val unit = QOrderUnitEntity.orderUnitEntity

    fun findApprovedAttempts(
        from: Instant,
        to: Instant,
        cursor: ProductSalesCursor?,
        limit: Int,
    ): List<ProductSalesCursor> {
        val afterCursor = cursor?.let { position ->
            attempt.approvedAt
                .gt(position.approvedAt)
                .or(attempt.approvedAt.eq(position.approvedAt).and(attempt.id.gt(position.attemptId)))
        }
        return queryFactory
            .select(attempt.approvedAt, attempt.id)
            .from(attempt)
            .where(attempt.approvedAt.goe(from), attempt.approvedAt.lt(to), afterCursor)
            .orderBy(attempt.approvedAt.asc(), attempt.id.asc())
            .limit(limit.toLong())
            .withTimeout()
            .fetch()
            .map { tuple ->
                ProductSalesCursor(
                    approvedAt = checkNotNull(tuple.get(attempt.approvedAt)),
                    attemptId = checkNotNull(tuple.get(attempt.id)),
                )
            }
    }

    fun sumActiveUnits(attemptIds: Collection<String>): List<ProductSaleResult> {
        val quantity = unit.count()
        return queryFactory
            .select(unit.productId, quantity)
            .from(order)
            .join(unit)
            .on(unit.orderId.eq(order.id))
            .where(
                order.activeAttemptId.`in`(attemptIds),
                order.status.`in`(COUNTED_STATUSES),
                unit.canceledAt.isNull,
            ).groupBy(unit.productId)
            .orderBy(unit.productId.asc())
            .withTimeout()
            .fetch()
            .map { tuple -> tuple.toSale(quantity) }
    }

    fun findTopActiveUnits(
        from: Instant,
        to: Instant,
        limit: Int,
    ): List<ProductSaleResult> {
        val quantity = unit.count()
        return queryFactory
            .select(unit.productId, quantity)
            .from(attempt)
            .join(order)
            .on(order.activeAttemptId.eq(attempt.id))
            .join(unit)
            .on(unit.orderId.eq(order.id))
            .where(
                attempt.approvedAt.goe(from),
                attempt.approvedAt.lt(to),
                order.status.`in`(COUNTED_STATUSES),
                unit.canceledAt.isNull,
            ).groupBy(unit.productId)
            .orderBy(quantity.desc(), unit.productId.asc())
            .limit(limit.toLong())
            .withTimeout()
            .fetch()
            .map { tuple -> tuple.toSale(quantity) }
    }

    private fun <T> JPAQuery<T>.withTimeout(): JPAQuery<T> {
        return setHint(QUERY_TIMEOUT_HINT, productSalesPolicy.queryTimeout.toMillis().toInt())
    }

    private fun Tuple.toSale(quantity: NumberExpression<Long>): ProductSaleResult {
        return ProductSaleResult(
            productId = checkNotNull(get(unit.productId)),
            quantity = checkNotNull(get(quantity)),
        )
    }

    companion object {
        private const val QUERY_TIMEOUT_HINT = "jakarta.persistence.query.timeout"
        private val COUNTED_STATUSES = listOf(OrderStatus.PAID, OrderStatus.HOLD)
    }
}
