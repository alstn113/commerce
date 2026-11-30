package com.daon.commerce.order.ordering.infra.persistence.repository

import com.daon.commerce.order.ordering.application.OrderListPolicy
import com.daon.commerce.order.ordering.application.dto.OrderListItemResult
import com.daon.commerce.order.ordering.domain.OrderStatus
import com.daon.commerce.order.ordering.infra.persistence.entity.OrderEntity
import com.daon.commerce.order.ordering.infra.persistence.entity.QOrderEntity
import com.daon.commerce.order.ordering.infra.persistence.entity.QOrderItemEntity
import com.daon.commerce.order.ordering.infra.persistence.entity.QOrderUnitEntity
import com.daon.commerce.order.product.infra.persistence.entity.QSkuEntity
import com.querydsl.core.types.Predicate
import com.querydsl.jpa.impl.JPAQueryFactory
import jakarta.persistence.EntityManager
import jakarta.persistence.LockModeType
import org.springframework.stereotype.Repository
import java.time.Instant

@Repository
class OrderQueryRepository(
    private val queryFactory: JPAQueryFactory,
    private val entityManager: EntityManager,
    private val orderListPolicy: OrderListPolicy,
) {
    private val order = QOrderEntity.orderEntity
    private val item = QOrderItemEntity.orderItemEntity
    private val unit = QOrderUnitEntity.orderUnitEntity
    private val sku = QSkuEntity.skuEntity

    fun findPage(
        userId: Long,
        before: Long?,
        status: OrderStatus?,
        limit: Int,
    ): List<OrderListItemResult> {
        val ids = findPageIds(
            userId = userId,
            before = before,
            status = status,
            limit = limit,
        )
        if (ids.isEmpty()) {
            return emptyList()
        }
        return queryFactory
            .select(
                order.id,
                order.status,
                order.totalAmount,
                order.discountAmount,
                order.paidAmount,
                order.canceledAmount,
                order.canceledUnitCount,
                order.itemCount,
                order.representativeName,
                order.createdAt,
            ).from(order)
            .where(order.userId.eq(userId), order.id.`in`(ids))
            .orderBy(order.id.desc())
            .setHint(QUERY_TIMEOUT_HINT, orderListPolicy.queryTimeout.toMillis().toInt())
            .fetch()
            .map { tuple ->
                OrderListItemResult(
                    orderId = checkNotNull(tuple.get(order.id)),
                    status = checkNotNull(tuple.get(order.status)).name,
                    totalAmount = checkNotNull(tuple.get(order.totalAmount)),
                    discountAmount = checkNotNull(tuple.get(order.discountAmount)),
                    paidAmount = checkNotNull(tuple.get(order.paidAmount)),
                    canceledAmount = checkNotNull(tuple.get(order.canceledAmount)),
                    canceledUnitCount = checkNotNull(tuple.get(order.canceledUnitCount)),
                    itemCount = checkNotNull(tuple.get(order.itemCount)),
                    representativeName = checkNotNull(tuple.get(order.representativeName)),
                    createdAt = checkNotNull(tuple.get(order.createdAt)),
                )
            }
    }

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

    fun expire(orderId: Long, now: Instant): Boolean {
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

    fun markPaid(orderId: Long, attemptId: String): Boolean {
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

    fun revertToPending(orderId: Long, attemptId: String): Boolean {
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

    fun recordCanceled(orderId: Long, unitCount: Int, amount: Long): Boolean {
        val updated = queryFactory
            .update(order)
            .set(order.canceledUnitCount, order.canceledUnitCount.add(unitCount))
            .set(order.canceledAmount, order.canceledAmount.add(amount))
            .where(order.id.eq(orderId))
            .execute()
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

    fun orderedSkuQuantities(orderId: Long): Map<Long, Int> {
        val quantity = item.quantity.sumLong()
        return queryFactory
            .select(item.skuId, quantity)
            .from(item)
            .where(item.orderId.eq(orderId))
            .groupBy(item.skuId)
            .fetch()
            .associate { tuple -> checkNotNull(tuple.get(item.skuId)) to checkNotNull(tuple.get(quantity)).toInt() }
    }

    fun restockActiveUnits(orderId: Long) {
        val count = unit.count()
        queryFactory
            .select(unit.skuId, count)
            .from(unit)
            .where(unit.orderId.eq(orderId), unit.canceledAt.isNull)
            .groupBy(unit.skuId)
            .orderBy(unit.skuId.asc())
            .fetch()
            .forEach { tuple ->
                val restocked = queryFactory
                    .update(sku)
                    .set(sku.stock, sku.stock.add(checkNotNull(tuple.get(count)).toInt()))
                    .where(sku.id.eq(tuple.get(unit.skuId)))
                    .execute()
                check(restocked == 1L) { "sku ${tuple.get(unit.skuId)} stock not restored" }
            }
    }

    private fun findPageIds(
        userId: Long,
        before: Long?,
        status: OrderStatus?,
        limit: Int,
    ): List<Long> {
        val index = if (status == null) USER_ID_ID_INDEX else USER_ID_STATUS_INDEX
        val clauses = mutableListOf("user_id = :userId")
        if (status != null) {
            clauses += "status = :status"
        }
        if (before != null) {
            clauses += "id < :before"
        }
        val query = entityManager.createNativeQuery(
            """
            SELECT id FROM orders FORCE INDEX ($index)
            WHERE ${clauses.joinToString(" AND ")}
            ORDER BY id DESC
            LIMIT :limit
            """.trimIndent(),
        )
        query.setParameter("userId", userId)
        if (status != null) {
            query.setParameter("status", status.name)
        }
        if (before != null) {
            query.setParameter("before", before)
        }
        query.setParameter("limit", limit)
        query.setHint(QUERY_TIMEOUT_HINT, orderListPolicy.queryTimeout.toMillis().toInt())
        return query.resultList.map { row -> (row as Number).toLong() }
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

    companion object {
        private const val QUERY_TIMEOUT_HINT = "jakarta.persistence.query.timeout"
        private const val USER_ID_ID_INDEX = "idx_orders_user_id_id"
        private const val USER_ID_STATUS_INDEX = "idx_orders_user_id_status"
    }
}
