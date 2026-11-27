package commerce.order.order.infra.persistence.repository

import com.querydsl.core.types.Predicate
import com.querydsl.jpa.impl.JPAQueryFactory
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
class OrderQueryRepository(private val queryFactory: JPAQueryFactory, private val entityManager: EntityManager) {
    private val order = QOrderEntity.orderEntity
    private val item = QOrderItemEntity.orderItemEntity
    private val unit = QOrderUnitEntity.orderUnitEntity
    private val product = QProductEntity.productEntity

    /** 부르는 쪽이 먼저 1차 캐시를 비웁니다(잠금 읽기가 낡은 엔티티를 돌려주지 않게). */
    fun lockWhere(vararg conditions: Predicate?): List<OrderEntity> =
        queryFactory
            .selectFrom(order)
            .where(*conditions)
            .orderBy(order.id.asc())
            .setLockMode(LockModeType.PESSIMISTIC_WRITE)
            .fetch()

    fun startPaying(orderId: Long, attemptId: String, discount: Long, now: Instant): Boolean =
        execute(
            queryFactory
                .update(order)
                .set(order.status, OrderStatus.PAYING.name)
                .set(order.activeAttemptId, attemptId)
                .set(order.discountAmount, discount)
                .set(order.paidAmount, order.totalAmount.subtract(discount))
                .where(order.id.eq(orderId), order.status.eq(OrderStatus.PENDING.name), order.payDeadline.gt(now)),
        )

    fun expire(orderId: Long, now: Instant): Boolean =
        move(orderId, OrderStatus.PENDING, OrderStatus.EXPIRED, order.payDeadline.loe(now))

    fun supersede(orderId: Long): Boolean = move(orderId, OrderStatus.PENDING, OrderStatus.EXPIRED)

    fun markPaid(orderId: Long, attemptId: String): Boolean =
        move(orderId, OrderStatus.PAYING, OrderStatus.PAID, order.activeAttemptId.eq(attemptId))

    fun hold(orderId: Long): Boolean = move(orderId, OrderStatus.PAID, OrderStatus.HOLD)

    fun revertToPending(orderId: Long, attemptId: String): Boolean =
        execute(
            queryFactory
                .update(order)
                .set(order.status, OrderStatus.PENDING.name)
                .setNull(order.activeAttemptId)
                .set(order.discountAmount, 0L)
                .set(order.paidAmount, order.totalAmount)
                .where(order.id.eq(orderId), order.status.eq(OrderStatus.PAYING.name), order.activeAttemptId.eq(attemptId)),
        )

    fun orderedQuantities(orderId: Long): Map<Long, Int> {
        val quantity = item.quantity.sumLong()
        return queryFactory
            .select(item.productId, quantity)
            .from(item)
            .where(item.orderId.eq(orderId))
            .groupBy(item.productId)
            .fetch()
            .associate { checkNotNull(it.get(item.productId)) to checkNotNull(it.get(quantity)).toInt() }
    }

    /** 상품 ID 순서로 한 줄씩: 주문 생성의 재고 차감(같은 순서)과 교착하지 않게. */
    fun restockActiveUnits(orderId: Long) {
        val count = unit.count()
        queryFactory
            .select(unit.productId, count)
            .from(unit)
            .where(unit.orderId.eq(orderId), unit.canceledAt.isNull)
            .groupBy(unit.productId)
            .orderBy(unit.productId.asc())
            .fetch()
            .forEach { row ->
                val quantity = checkNotNull(row.get(count)).toInt()
                execute(
                    queryFactory
                        .update(product)
                        .set(product.stock, product.stock.add(quantity))
                        .where(product.id.eq(row.get(unit.productId))),
                )
            }
    }

    private fun move(orderId: Long, from: OrderStatus, to: OrderStatus, vararg conditions: Predicate): Boolean =
        execute(
            queryFactory
                .update(order)
                .set(order.status, to.name)
                .where(order.id.eq(orderId), order.status.eq(from.name), *conditions),
        )

    private fun execute(update: com.querydsl.jpa.impl.JPAUpdateClause) = entityManager.executeFresh(update) == 1L
}
