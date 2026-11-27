package commerce.order.order.infra.persistence.repository

import com.querydsl.core.types.Predicate
import com.querydsl.jpa.impl.JPAQueryFactory
import com.querydsl.jpa.impl.JPAUpdateClause
import commerce.order.common.infra.persistence.executeFresh
import commerce.order.order.domain.OrderStatus
import commerce.order.order.infra.persistence.entity.OrderEntity
import commerce.order.order.infra.persistence.entity.QOrderEntity
import commerce.order.order.infra.persistence.entity.QOrderItemEntity
import commerce.order.order.infra.persistence.entity.QOrderUnitEntity
import commerce.order.product.infra.persistence.entity.QProductEntity
import jakarta.persistence.EntityManager
import jakarta.persistence.LockModeType
import org.springframework.stereotype.Repository
import java.time.Instant

@Repository
class OrderQueryRepository(
    private val queryFactory: JPAQueryFactory,
    private val entityManager: EntityManager,
) {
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
        return execute(
            queryFactory
                .update(order)
                .set(order.status, OrderStatus.PAYING.name)
                .set(order.activeAttemptId, attemptId)
                .set(order.discountAmount, discount)
                .set(order.paidAmount, order.totalAmount.subtract(discount))
                .where(order.id.eq(orderId), order.status.eq(OrderStatus.PENDING.name), order.payDeadline.gt(now)),
        )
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
        return execute(
            queryFactory
                .update(order)
                .set(order.status, OrderStatus.PENDING.name)
                .setNull(order.activeAttemptId)
                .set(order.discountAmount, 0L)
                .set(order.paidAmount, order.totalAmount)
                .where(
                    order.id.eq(orderId),
                    order.status.eq(OrderStatus.PAYING.name),
                    order.activeAttemptId.eq(attemptId),
                ),
        )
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
                execute(
                    queryFactory
                        .update(product)
                        .set(product.stock, product.stock.add(quantity))
                        .where(product.id.eq(tuple.get(unit.productId))),
                )
            }
    }

    private fun move(
        orderId: Long,
        from: OrderStatus,
        to: OrderStatus,
        condition: Predicate? = null,
    ): Boolean {
        return execute(
            queryFactory
                .update(order)
                .set(order.status, to.name)
                .where(order.id.eq(orderId), order.status.eq(from.name), condition),
        )
    }

    private fun execute(update: JPAUpdateClause): Boolean {
        return entityManager.executeFresh(update) == 1L
    }
}
