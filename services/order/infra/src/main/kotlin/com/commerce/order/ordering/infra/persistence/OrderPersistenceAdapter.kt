package com.commerce.order.ordering.infra.persistence

import com.commerce.order.common.domain.CancelFault
import com.commerce.order.ordering.application.OrderRepository
import com.commerce.order.ordering.application.dto.HeldOrder
import com.commerce.order.ordering.application.dto.OrderLine
import com.commerce.order.ordering.application.dto.OrderListItemResult
import com.commerce.order.ordering.application.dto.OrderResult
import com.commerce.order.ordering.application.dto.PaidOrder
import com.commerce.order.ordering.application.dto.PaymentAttemptResult
import com.commerce.order.ordering.domain.Order
import com.commerce.order.ordering.domain.OrderStatus
import com.commerce.order.ordering.domain.OrderUnit
import com.commerce.order.ordering.infra.persistence.entity.OrderEntity
import com.commerce.order.ordering.infra.persistence.entity.OrderItemEntity
import com.commerce.order.ordering.infra.persistence.entity.OrderUnitEntity
import com.commerce.order.ordering.infra.persistence.entity.QOrderEntity
import com.commerce.order.ordering.infra.persistence.repository.OrderItemJpaRepository
import com.commerce.order.ordering.infra.persistence.repository.OrderJpaRepository
import com.commerce.order.ordering.infra.persistence.repository.OrderQueryRepository
import com.commerce.order.ordering.infra.persistence.repository.OrderUnitJpaRepository
import com.commerce.order.payment.infra.persistence.entity.PaymentAttemptEntity
import com.commerce.order.payment.infra.persistence.repository.PaymentAttemptJpaRepository
import jakarta.persistence.EntityManager
import org.springframework.data.domain.Limit
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Isolation
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

@Repository
@Transactional
class OrderPersistenceAdapter(
    private val orderJpaRepository: OrderJpaRepository,
    private val orderItemJpaRepository: OrderItemJpaRepository,
    private val orderUnitJpaRepository: OrderUnitJpaRepository,
    private val paymentAttemptJpaRepository: PaymentAttemptJpaRepository,
    private val orderQueryRepository: OrderQueryRepository,
    private val entityManager: EntityManager,
) : OrderRepository {
    private val order = QOrderEntity.orderEntity

    override fun insert(
        userId: Long,
        checkoutId: Long,
        payDeadline: Instant,
        lines: List<OrderLine>,
        now: Instant,
    ): Long {
        require(lines.isNotEmpty()) { "order needs at least one line" }
        val total = lines.sumOf { line -> line.price * line.quantity }
        val created =
            OrderEntity(
                userId = userId,
                checkoutId = checkoutId,
                status = OrderStatus.PENDING,
                totalAmount = total,
                paidAmount = total,
                payDeadline = payDeadline,
                createdAt = now,
                itemCount = lines.size,
                representativeName = lines.first().name,
            )
        entityManager.persist(created)
        val orderId = checkNotNull(created.id) { "order id not generated" }
        lines.forEach { line -> insertItem(orderId, line) }
        entityManager.flush()
        return orderId
    }

    private fun insertItem(orderId: Long, line: OrderLine) {
        val item = OrderItemEntity(
            orderId = orderId,
            skuId = line.skuId,
            productId = line.productId,
            productName = line.name,
            optionSummary = line.optionSummary,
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
                    skuId = line.skuId,
                    productId = line.productId,
                    unitPrice = line.price,
                    paidAmount = line.price,
                ),
            )
        }
    }

    override fun lock(orderId: Long, userId: Long?): Order? {
        val ownerCondition = userId?.let { owner -> order.userId.eq(owner) }
        return orderQueryRepository
            .lockWhere(order.id.eq(orderId), ownerCondition)
            .firstOrNull()
            ?.toDomain()
    }

    override fun findUserId(orderId: Long): Long {
        return checkNotNull(orderJpaRepository.findUserId(orderId)) { "order $orderId" }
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

    override fun expire(orderId: Long, now: Instant): Boolean {
        return orderQueryRepository.expire(
            orderId = orderId,
            now = now,
        )
    }

    override fun markPaid(orderId: Long, attemptId: String): Boolean {
        return orderQueryRepository.markPaid(
            orderId = orderId,
            attemptId = attemptId,
        )
    }

    override fun revertToPending(orderId: Long, attemptId: String): Boolean {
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

    override fun markCanceled(orderId: Long, completedAt: Instant, fault: CancelFault?) {
        orderJpaRepository.markCanceled(
            id = orderId,
            completedAt = completedAt,
            fault = fault,
        )
    }

    override fun updateCouponResult(orderId: Long, result: String?) {
        orderJpaRepository.updateCouponResult(
            id = orderId,
            result = result,
        )
    }

    override fun findExpiredPendingIds(now: Instant, limit: Int): List<Long> {
        return orderJpaRepository.findExpiredPendingIds(
            now = now,
            limit = Limit.of(limit),
        )
    }

    override fun lockPendingIds(userId: Long): List<Long> {
        // 왜: 승인 시작은 주문 PK를 먼저 잠그고 상태 인덱스를 고치므로, 여기서도 PK를 먼저 잠가야 같은 사용자의 두 흐름이 교착하지 않습니다
        val candidateIds = orderJpaRepository.findPendingIds(userId)
        if (candidateIds.isEmpty()) {
            return emptyList()
        }
        return orderJpaRepository.lockPendingIdsByPrimaryKey(
            ids = candidateIds,
            userId = userId,
        )
    }

    override fun supersede(orderId: Long): Boolean {
        return orderQueryRepository.supersede(orderId)
    }

    override fun orderedQuantities(orderId: Long): Map<Long, Int> {
        return orderQueryRepository.orderedQuantities(orderId)
    }

    override fun orderedSkuQuantities(orderId: Long): Map<Long, Int> {
        return orderQueryRepository.orderedSkuQuantities(orderId)
    }

    override fun findHeldIds(): List<Long> {
        return orderJpaRepository.findHeldIds()
    }

    override fun lockPaid(orderId: Long, userId: Long): PaidOrder? {
        val locked = lockWhere(
            orderId = orderId,
            status = OrderStatus.PAID,
            userId = userId,
        ) ?: return null
        val attempt = attemptOf(locked) ?: return null
        return PaidOrder(
            attemptId = attempt.id,
            paymentKey = checkNotNull(attempt.paymentKey) { "attempt ${attempt.id} has no payment key" },
            usageId = attempt.usageId,
            approvedAt = attempt.approvedAt,
        )
    }

    override fun lockHeld(orderId: Long): HeldOrder? {
        val locked = lockWhere(
            orderId = orderId,
            status = OrderStatus.HOLD,
        ) ?: return null
        val attempt = attemptOf(locked) ?: return null
        return HeldOrder(
            userId = locked.userId,
            attemptId = attempt.id,
            paymentKey = checkNotNull(attempt.paymentKey) { "attempt ${attempt.id} has no payment key" },
            usageId = attempt.usageId,
            remainingPaid = orderUnitJpaRepository.sumActivePaid(orderId),
            approvedAmount = attempt.amount,
            approvedAt = attempt.approvedAt,
        )
    }

    private fun lockWhere(orderId: Long, status: OrderStatus, userId: Long? = null): OrderEntity? {
        val ownerCondition = userId?.let { owner -> order.userId.eq(owner) }
        return orderQueryRepository
            .lockWhere(order.id.eq(orderId), order.status.eq(status), ownerCondition)
            .firstOrNull()
    }

    private fun attemptOf(locked: OrderEntity): PaymentAttemptEntity? {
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

    override fun cancelUnits(orderId: Long, units: List<OrderUnit>, now: Instant) {
        if (units.isEmpty()) {
            return
        }
        val canceled = orderUnitJpaRepository.cancel(
            orderId = orderId,
            ids = units.map { unit -> unit.id },
            now = now,
        )
        check(canceled == units.size) { "order $orderId: ${units.size} units to cancel but $canceled were active" }
        val recorded = orderQueryRepository.recordCanceled(
            orderId = orderId,
            unitCount = units.size,
            amount = units.sumOf { unit -> unit.paid },
        )
        check(recorded) { "order $orderId: canceled counters not updated" }
    }

    override fun restockActiveUnits(orderId: Long) {
        orderQueryRepository.restockActiveUnits(orderId)
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    override fun findPage(
        userId: Long,
        before: Long?,
        status: OrderStatus?,
        limit: Int,
    ): List<OrderListItemResult> {
        return orderQueryRepository.findPage(
            userId = userId,
            before = before,
            status = status,
            limit = limit,
        )
    }

    override fun findResult(orderId: Long): OrderResult? {
        val found = orderJpaRepository.findByIdOrNull(orderId) ?: return null
        return OrderResult(
            orderId = orderId,
            userId = found.userId,
            status = found.status.name,
            totalAmount = found.totalAmount,
            discountAmount = found.discountAmount,
            paidAmount = found.paidAmount,
            activeAttemptId = found.activeAttemptId,
            couponResult = found.couponResult,
            items = orderItemJpaRepository.findAllByOrderIdOrderById(orderId).map { item -> item.toResult() },
            units = orderUnitJpaRepository.findAllByOrderIdOrderById(orderId).map { unit -> unit.toResult() },
            attempts =
            paymentAttemptJpaRepository.findAllByOrderIdOrderByCreatedAt(orderId).map { attempt ->
                PaymentAttemptResult(
                    attemptId = attempt.id,
                    status = attempt.status.name,
                    usageId = attempt.usageId,
                    amount = attempt.amount,
                )
            },
        )
    }
}
