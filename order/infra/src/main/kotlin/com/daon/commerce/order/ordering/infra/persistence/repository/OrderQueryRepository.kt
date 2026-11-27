package com.daon.commerce.order.ordering.infra.persistence.repository

import com.daon.commerce.order.ordering.domain.OrderStatus
import com.daon.commerce.order.ordering.infra.persistence.entity.OrderEntity
import com.daon.commerce.order.ordering.infra.persistence.entity.QOrderEntity
import com.daon.commerce.order.ordering.infra.persistence.entity.QOrderItemEntity
import com.daon.commerce.order.ordering.infra.persistence.entity.QOrderUnitEntity
import com.daon.commerce.order.product.infra.persistence.entity.QProductEntity
import com.querydsl.core.types.Predicate
import com.querydsl.jpa.impl.JPAQueryFactory
import jakarta.persistence.LockModeType
import org.springframework.stereotype.Repository
import java.time.Instant

@Repository
class OrderQueryRepository(private val queryFactory: JPAQueryFactory) {
    private val order = QOrderEntity.orderEntity
    private val item = QOrderItemEntity.orderItemEntity
    private val unit = QOrderUnitEntity.orderUnitEntity
    private val product = QProductEntity.productEntity

    fun lockWhere(vararg conditions: Predicate?): List<OrderEntity> {
        return queryFactory
            .selectFrom(order)
            .where(*conditions)
            .orderBy(order.id.asc())
            .setLockMode(LockModeType.PESSIMISTIC_WRITE)
            .fetch()
    }

    fun startPaying(
        orderId: Long,
        attemptId: String,
        discount: Long,
        now: Instant,
    ): Boolean {
        val updated = queryFactory
            .update(order)
            .set(order.status, OrderStatus.PAYING)
            .set(order.activeAttemptId, attemptId)
            .set(order.discountAmount, discount)
            .set(order.paidAmount, order.totalAmount.subtract(discount))
            .where(order.id.eq(orderId), order.status.eq(OrderStatus.PENDING), order.payDeadline.gt(now))
            .execute()
        return updated == 1L
    }

    fun expire(
        orderId: Long,
        now: Instant,
    ): Boolean {
        return move(
            orderId = orderId,
            from = OrderStatus.PENDING,
            to = OrderStatus.EXPIRED,
            condition = order.payDeadline.loe(now),
        )
    }

    fun supersede(orderId: Long): Boolean {
        return move(
            orderId = orderId,
            from = OrderStatus.PENDING,
            to = OrderStatus.EXPIRED,
        )
    }

    fun markPaid(
        orderId: Long,
        attemptId: String,
    ): Boolean {
        return move(
            orderId = orderId,
            from = OrderStatus.PAYING,
            to = OrderStatus.PAID,
            condition = order.activeAttemptId.eq(attemptId),
        )
    }

    fun hold(orderId: Long): Boolean {
        return move(
            orderId = orderId,
            from = OrderStatus.PAID,
            to = OrderStatus.HOLD,
        )
    }

    fun revertToPending(
        orderId: Long,
        attemptId: String,
    ): Boolean {
        val updated = queryFactory
            .update(order)
            .set(order.status, OrderStatus.PENDING)
            .setNull(order.activeAttemptId)
            .set(order.discountAmount, 0L)
            .set(order.paidAmount, order.totalAmount)
            .where(
                order.id.eq(orderId),
                order.status.eq(OrderStatus.PAYING),
                order.activeAttemptId.eq(attemptId),
            ).execute()
        return updated == 1L
    }

    fun orderedQuantities(orderId: Long): Map<Long, Int> {
        val quantity = item.quantity.sumLong()
        return queryFactory
            .select(item.productId, quantity)
            .from(item)
            .where(item.orderId.eq(orderId))
            .groupBy(item.productId)
            .fetch()
            .associate { tuple -> checkNotNull(tuple.get(item.productId)) to checkNotNull(tuple.get(quantity)).toInt() }
    }

    fun restockActiveUnits(orderId: Long) {
        val count = unit.count()
        queryFactory
            .select(unit.productId, count)
            .from(unit)
            .where(unit.orderId.eq(orderId), unit.canceledAt.isNull)
            .groupBy(unit.productId)
            .orderBy(unit.productId.asc())
            .fetch()
            .forEach { tuple ->
                val quantity = checkNotNull(tuple.get(count)).toInt()
                queryFactory
                    .update(product)
                    .set(product.stock, product.stock.add(quantity))
                    .where(product.id.eq(tuple.get(unit.productId)))
                    .execute()
            }
    }

    private fun move(
        orderId: Long,
        from: OrderStatus,
        to: OrderStatus,
        condition: Predicate? = null,
    ): Boolean {
        val updated = queryFactory
            .update(order)
            .set(order.status, to)
            .where(order.id.eq(orderId), order.status.eq(from), condition)
            .execute()
        return updated == 1L
    }
}
