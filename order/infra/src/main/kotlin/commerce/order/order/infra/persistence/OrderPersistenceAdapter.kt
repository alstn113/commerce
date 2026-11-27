package commerce.order.order.infra.persistence

import commerce.order.cart.application.dto.CartLine
import commerce.order.common.domain.CancelFault
import commerce.order.common.infra.persistence.forgetCached
import commerce.order.order.application.dto.HeldOrder
import commerce.order.order.application.dto.OrderResult
import commerce.order.order.application.dto.PaidOrder
import commerce.order.order.application.dto.PaymentAttemptResult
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
    private val orderJpaRepository: OrderJpaRepository,
    private val orderUnitJpaRepository: OrderUnitJpaRepository,
    private val paymentAttemptJpaRepository: PaymentAttemptJpaRepository,
    private val orderQueryRepository: OrderQueryRepository,
    private val entityManager: EntityManager,
) : OrderRepository {
    private val order = QOrderEntity.orderEntity

    override fun insert(
        userId: Long,
        total: Long,
        payDeadline: Instant,
        lines: List<CartLine>,
        now: Instant,
    ): Long {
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
        lines.forEach { line -> insertItem(orderId, line) }
        entityManager.flush()
        return orderId
    }

    private fun insertItem(
        orderId: Long,
        line: CartLine,
    ) {
        val item = OrderItemEntity(
            orderId = orderId,
            productId = line.productId,
            unitPrice = line.price,
            quantity = line.quantity,
        )
        entityManager.persist(item)
        val itemId = checkNotNull(item.id) { "order item id not generated" }
        repeat(line.quantity) {
            entityManager.persist(
                OrderUnitEntity(
                    orderId = orderId,
                    itemId = itemId,
                    productId = line.productId,
                    unitPrice = line.price,
                    paid = line.price,
                ),
            )
        }
    }

    override fun lock(
        orderId: Long,
        userId: Long?,
    ): Order? {
        entityManager.forgetCached()
        val ownerCondition = userId?.let { owner -> order.userId.eq(owner) }
        return orderQueryRepository
            .lockWhere(order.id.eq(orderId), ownerCondition)
            .firstOrNull()
            ?.toDomain()
    }

    override fun userIdOf(orderId: Long): Long {
        return checkNotNull(orderJpaRepository.findUserId(orderId)) { "order $orderId" }
    }

    override fun paidAmount(orderId: Long): Long {
        return checkNotNull(orderJpaRepository.findPaidAmount(orderId)) { "order $orderId" }
    }

    override fun startPaying(
        orderId: Long,
        attemptId: String,
        discount: Long,
        now: Instant,
    ): Boolean {
        return orderQueryRepository.startPaying(
            orderId = orderId,
            attemptId = attemptId,
            discount = discount,
            now = now,
        )
    }

    override fun expire(
        orderId: Long,
        now: Instant,
    ): Boolean {
        return orderQueryRepository.expire(
            orderId = orderId,
            now = now,
        )
    }

    override fun markPaid(
        orderId: Long,
        attemptId: String,
    ): Boolean {
        return orderQueryRepository.markPaid(
            orderId = orderId,
            attemptId = attemptId,
        )
    }

    override fun revertToPending(
        orderId: Long,
        attemptId: String,
    ): Boolean {
        val reverted = orderQueryRepository.revertToPending(
            orderId = orderId,
            attemptId = attemptId,
        )
        if (reverted) {
            orderUnitJpaRepository.resetDiscounts(orderId)
        }
        return reverted
    }

    override fun hold(orderId: Long): Boolean {
        return orderQueryRepository.hold(orderId)
    }

    override fun markCanceled(
        orderId: Long,
        completedAt: Instant,
        fault: CancelFault?,
    ) {
        orderJpaRepository.markCanceled(
            id = orderId,
            completedAt = completedAt,
            fault = fault?.name,
        )
    }

    override fun setCouponResult(
        orderId: Long,
        result: String?,
    ) {
        orderJpaRepository.updateCouponResult(
            id = orderId,
            result = result,
        )
    }

    override fun expiredPendingIds(now: Instant): List<Long> {
        return orderJpaRepository.findExpiredPendingIds(
            now = now,
            limit = Limit.of(EXPIRE_BATCH_SIZE),
        )
    }

    override fun pendingIds(userId: Long): List<Long> {
        entityManager.forgetCached()
        return orderQueryRepository
            .lockWhere(order.userId.eq(userId), order.status.eq(OrderStatus.PENDING.name))
            .map { pending -> checkNotNull(pending.id) }
    }

    override fun supersede(orderId: Long): Boolean {
        return orderQueryRepository.supersede(orderId)
    }

    override fun orderedQuantities(orderId: Long): Map<Long, Int> {
        return orderQueryRepository.orderedQuantities(orderId)
    }

    override fun heldIds(): List<Long> {
        return orderJpaRepository.findHeldIds()
    }

    override fun lockPaid(
        orderId: Long,
        userId: Long,
    ): PaidOrder? {
        val attempt = lockWithAttempt(
            orderId = orderId,
            status = OrderStatus.PAID,
            userId = userId,
        ) ?: return null
        return PaidOrder(
            attemptId = attempt.id,
            paymentKey = checkNotNull(attempt.paymentKey) { "attempt ${attempt.id} has no payment key" },
            usageId = attempt.usageId,
        )
    }

    override fun lockHeld(orderId: Long): HeldOrder? {
        val attempt = lockWithAttempt(
            orderId = orderId,
            status = OrderStatus.HOLD,
        ) ?: return null
        return HeldOrder(
            attemptId = attempt.id,
            paymentKey = checkNotNull(attempt.paymentKey) { "attempt ${attempt.id} has no payment key" },
            usageId = attempt.usageId,
            remainingPaid = orderUnitJpaRepository.sumActivePaid(orderId),
        )
    }

    private fun lockWithAttempt(
        orderId: Long,
        status: OrderStatus,
        userId: Long? = null,
    ): PaymentAttemptEntity? {
        entityManager.forgetCached()
        val ownerCondition = userId?.let { owner -> order.userId.eq(owner) }
        val locked =
            orderQueryRepository
                .lockWhere(order.id.eq(orderId), order.status.eq(status.name), ownerCondition)
                .firstOrNull()
                ?: return null
        return locked.activeAttemptId?.let { attemptId -> paymentAttemptJpaRepository.findByIdOrNull(attemptId) }
    }

    override fun units(orderId: Long): List<OrderUnit> {
        return orderUnitJpaRepository.findAllByOrderIdOrderById(orderId).map { unit -> unit.toDomain() }
    }

    override fun activeUnits(orderId: Long): List<OrderUnit> {
        return orderUnitJpaRepository
            .findAllByOrderIdAndCanceledAtIsNullOrderById(orderId)
            .map { unit -> unit.toDomain() }
    }

    override fun applyDiscounts(discounts: Map<Long, Long>) {
        discounts.forEach { (unitId, discount) ->
            orderUnitJpaRepository.applyDiscount(
                id = unitId,
                discount = discount,
            )
        }
    }

    override fun cancelUnits(
        unitIds: List<Long>,
        now: Instant,
    ) {
        if (unitIds.isEmpty()) {
            return
        }
        orderUnitJpaRepository.cancel(
            ids = unitIds,
            now = now,
        )
    }

    override fun restockActiveUnits(orderId: Long) {
        orderQueryRepository.restockActiveUnits(orderId)
    }

    override fun findResult(orderId: Long): OrderResult? {
        val found = orderJpaRepository.findByIdOrNull(orderId) ?: return null
        return OrderResult(
            orderId = orderId,
            userId = found.userId,
            status = found.status,
            totalAmount = found.totalAmount,
            discountAmount = found.discountAmount,
            paidAmount = found.paidAmount,
            activeAttemptId = found.activeAttemptId,
            couponResult = found.couponResult,
            units = orderUnitJpaRepository.findAllByOrderIdOrderById(orderId).map { unit -> unit.toResult() },
            attempts =
            paymentAttemptJpaRepository.findAllByOrderIdOrderByCreatedAt(orderId).map { attempt ->
                PaymentAttemptResult(
                    attemptId = attempt.id,
                    status = attempt.status,
                    usageId = attempt.usageId,
                    amount = attempt.amount,
                )
            },
        )
    }

    companion object {
        const val EXPIRE_BATCH_SIZE = 500
    }
}
