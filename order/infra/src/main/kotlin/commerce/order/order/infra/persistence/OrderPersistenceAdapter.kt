package commerce.order.order.infra.persistence

import commerce.order.cancel.domain.CancelFault
import commerce.order.cart.application.dto.CartLine
import commerce.order.common.infra.persistence.forgetCached
import commerce.order.order.application.dto.HeldOrder
import commerce.order.order.application.dto.OrderView
import commerce.order.order.application.dto.PaidOrder
import commerce.order.order.application.dto.PaymentAttemptView
import commerce.order.order.application.port.OrderRepository
import commerce.order.order.domain.Order
import commerce.order.order.domain.OrderStatus
import commerce.order.order.domain.OrderUnit
import commerce.order.order.infra.persistence.entity.OrderEntity
import commerce.order.order.infra.persistence.entity.OrderItemEntity
import commerce.order.order.infra.persistence.entity.OrderUnitEntity
import commerce.order.order.infra.persistence.entity.QOrderEntity
import commerce.order.order.infra.persistence.repository.OrderJpaRepository
import commerce.order.order.infra.persistence.repository.OrderQueryRepository
import commerce.order.order.infra.persistence.repository.OrderUnitJpaRepository
import commerce.order.payment.infra.persistence.entity.PaymentAttemptEntity
import commerce.order.payment.infra.persistence.repository.PaymentAttemptJpaRepository
import jakarta.persistence.EntityManager
import org.springframework.data.domain.Limit
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

@Repository
@Transactional
class OrderPersistenceAdapter(
    private val orders: OrderJpaRepository,
    private val units: OrderUnitJpaRepository,
    private val attempts: PaymentAttemptJpaRepository,
    private val queries: OrderQueryRepository,
    private val entityManager: EntityManager,
) : OrderRepository {
    private val order = QOrderEntity.orderEntity

    override fun insert(userId: Long, total: Long, payDeadline: Instant, lines: List<CartLine>, now: Instant): Long {
        val created =
            OrderEntity(
                userId = userId,
                status = OrderStatus.PENDING.name,
                totalAmount = total,
                paidAmount = total,
                payDeadline = payDeadline,
                createdAt = now,
            )
        entityManager.persist(created)
        val orderId = checkNotNull(created.id) { "order id not generated" }
        lines.forEach { line ->
            val item = OrderItemEntity(orderId = orderId, productId = line.productId, unitPrice = line.price, quantity = line.quantity)
            entityManager.persist(item)
            val itemId = checkNotNull(item.id) { "order item id not generated" }
            // 수량 하나 = 한 행. 부분 취소는 이 행에 저장된 실결제액만 환불합니다.
            repeat(line.quantity) {
                entityManager.persist(
                    OrderUnitEntity(orderId = orderId, itemId = itemId, productId = line.productId, unitPrice = line.price, paid = line.price),
                )
            }
        }
        entityManager.flush()
        return orderId
    }

    override fun lock(orderId: Long, userId: Long?): Order? {
        entityManager.forgetCached()
        return queries.lockWhere(order.id.eq(orderId), userId?.let { order.userId.eq(it) }).firstOrNull()?.toDomain()
    }

    override fun userIdOf(orderId: Long) = checkNotNull(orders.findUserId(orderId)) { "order $orderId" }

    override fun paidAmount(orderId: Long) = checkNotNull(orders.findPaidAmount(orderId)) { "order $orderId" }

    override fun startPaying(orderId: Long, attemptId: String, discount: Long, now: Instant) = queries.startPaying(orderId, attemptId, discount, now)

    override fun expire(orderId: Long, now: Instant) = queries.expire(orderId, now)

    override fun markPaid(orderId: Long, attemptId: String) = queries.markPaid(orderId, attemptId)

    override fun revertToPending(orderId: Long, attemptId: String): Boolean {
        val reverted = queries.revertToPending(orderId, attemptId)
        if (reverted) units.resetDiscounts(orderId)
        return reverted
    }

    override fun hold(orderId: Long) = queries.hold(orderId)

    override fun markCanceled(orderId: Long, completedAt: Instant, fault: CancelFault?) {
        orders.markCanceled(orderId, completedAt, fault?.name)
    }

    override fun setCouponResult(orderId: Long, result: String?) {
        orders.updateCouponResult(orderId, result)
    }

    override fun expiredPendingIds(now: Instant): List<Long> = orders.findExpiredPendingIds(now, Limit.of(500))

    override fun pendingIds(userId: Long): List<Long> {
        entityManager.forgetCached()
        return queries.lockWhere(order.userId.eq(userId), order.status.eq(OrderStatus.PENDING.name)).map { checkNotNull(it.id) }
    }

    override fun supersede(orderId: Long) = queries.supersede(orderId)

    override fun orderedQuantities(orderId: Long): Map<Long, Int> = queries.orderedQuantities(orderId)

    override fun heldIds(): List<Long> = orders.findHeldIds()

    // orders 행만 잠그고 시도는 잠금 없이 읽습니다(잠금 순서 orders → payment_attempts를 지키려고).
    override fun lockPaid(orderId: Long, userId: Long): PaidOrder? {
        val attempt = lockWithAttempt(orderId, OrderStatus.PAID, userId) ?: return null
        return PaidOrder(attempt.id, checkNotNull(attempt.paymentKey) { "attempt ${attempt.id} has no payment key" }, attempt.usageId)
    }

    override fun lockHeld(orderId: Long): HeldOrder? {
        val attempt = lockWithAttempt(orderId, OrderStatus.HOLD) ?: return null
        val paymentKey = checkNotNull(attempt.paymentKey) { "attempt ${attempt.id} has no payment key" }
        return HeldOrder(attempt.id, paymentKey, attempt.usageId, units.sumActivePaid(orderId))
    }

    private fun lockWithAttempt(orderId: Long, status: OrderStatus, userId: Long? = null): PaymentAttemptEntity? {
        entityManager.forgetCached()
        val locked =
            queries.lockWhere(order.id.eq(orderId), order.status.eq(status.name), userId?.let { order.userId.eq(it) }).firstOrNull()
                ?: return null
        return locked.activeAttemptId?.let { attempts.findByIdOrNull(it) }
    }

    override fun units(orderId: Long): List<OrderUnit> = units.findAllByOrderIdOrderById(orderId).map { it.toDomain() }

    override fun activeUnits(orderId: Long): List<OrderUnit> = units.findAllByOrderIdAndCanceledAtIsNullOrderById(orderId).map { it.toDomain() }

    override fun applyDiscounts(discounts: Map<Long, Long>) {
        discounts.forEach { (unitId, discount) -> units.applyDiscount(unitId, discount) }
    }

    override fun cancelUnits(unitIds: List<Long>, now: Instant) {
        if (unitIds.isEmpty()) return
        units.cancel(unitIds, now)
    }

    override fun restockActiveUnits(orderId: Long) = queries.restockActiveUnits(orderId)

    override fun view(orderId: Long): OrderView? {
        val found = orders.findByIdOrNull(orderId) ?: return null
        return OrderView(
            orderId = orderId,
            userId = found.userId,
            status = found.status,
            totalAmount = found.totalAmount,
            discountAmount = found.discountAmount,
            paidAmount = found.paidAmount,
            activeAttemptId = found.activeAttemptId,
            couponResult = found.couponResult,
            units = units.findAllByOrderIdOrderById(orderId).map { it.toView() },
            attempts =
                attempts.findAllByOrderIdOrderByCreatedAt(orderId).map {
                    PaymentAttemptView(attemptId = it.id, status = it.status, usageId = it.usageId, amount = it.amount)
                },
        )
    }
}
