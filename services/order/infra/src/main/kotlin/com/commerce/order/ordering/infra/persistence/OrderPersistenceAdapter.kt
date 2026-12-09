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
import com.commerce.order.ordering.domain.OrderItemUnit
import com.commerce.order.ordering.domain.OrderStatus
import com.commerce.order.ordering.infra.persistence.entity.OrderEntity
import com.commerce.order.ordering.infra.persistence.entity.OrderItemEntity
import com.commerce.order.ordering.infra.persistence.entity.QOrderEntity
import com.commerce.order.ordering.infra.persistence.repository.OrderItemJpaRepository
import com.commerce.order.ordering.infra.persistence.repository.OrderItemUnitJpaRepository
import com.commerce.order.ordering.infra.persistence.repository.OrderJpaRepository
import com.commerce.order.ordering.infra.persistence.repository.OrderQueryRepository
import com.commerce.order.payment.infra.persistence.entity.PaymentAttemptEntity
import com.commerce.order.payment.infra.persistence.repository.PaymentAttemptJpaRepository
import jakarta.persistence.EntityManager
import org.springframework.data.domain.Limit
import org.springframework.data.repository.findByIdOrNull
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Isolation
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

@Repository
@Transactional
class OrderPersistenceAdapter(
    private val orderJpaRepository: OrderJpaRepository,
    private val orderItemJpaRepository: OrderItemJpaRepository,
    private val orderItemUnitJpaRepository: OrderItemUnitJpaRepository,
    private val paymentAttemptJpaRepository: PaymentAttemptJpaRepository,
    private val orderQueryRepository: OrderQueryRepository,
    private val entityManager: EntityManager,
    private val jdbc: JdbcClient,
) : OrderRepository {
    private val order = QOrderEntity.orderEntity

    override fun insert(
        userId: Long,
        checkoutId: Long,
        paymentStartDeadline: Instant,
        lines: List<OrderLine>,
        now: Instant,
        reservationDeadline: Instant,
    ): Long {
        require(lines.isNotEmpty()) { "order needs at least one line" }
        val total = lines.sumOf { line -> line.price * line.quantity }
        val created =
            OrderEntity(
                userId = userId,
                checkoutId = checkoutId,
                status = OrderStatus.PENDING,
                totalAmount = total,
                amountAfterDiscount = total,
                paymentStartDeadline = paymentStartDeadline,
                reservationDeadline = reservationDeadline,
                createdAt = now,
                lineItemCount = lines.size,
                representativeName = lines.first().name,
            )
        entityManager.persist(created)
        val orderId = checkNotNull(created.id) { "order id not generated" }
        insertItemsWithUnits(orderId, lines)
        return orderId
    }

    private fun insertItemsWithUnits(orderId: Long, lines: List<OrderLine>) {
        val quantity = lines.sumOf { line -> line.quantity }
        val unitParameters = mutableListOf<Long>()
        lines.forEach { line ->
            val orderItemId = insertItem(orderId, line)
            val parameters = listOf(orderId, orderItemId, line.skuId, line.productId, line.price, line.price)
            repeat(line.quantity) { unitParameters.addAll(parameters) }
        }
        entityManager.flush()
        val values = List(quantity) { "(?, ?, ?, ?, ?, ?)" }.joinToString(", ")
        val inserted = jdbc
            .sql(
                """
                INSERT INTO order_item_units (order_id, order_item_id, sku_id, product_id, unit_price, amount_after_discount)
                VALUES $values
                """.trimIndent(),
            ).params(unitParameters)
            .update()
        check(inserted == quantity) { "order $orderId: expected $quantity units, inserted $inserted" }
    }

    private fun insertItem(orderId: Long, line: OrderLine): Long {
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
        return checkNotNull(item.id) { "order item id not generated" }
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

    override fun expirePaying(orderId: Long, now: Instant): Boolean {
        return orderQueryRepository.expirePaying(orderId, now)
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
            orderItemUnitJpaRepository.resetDiscounts(orderId)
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

    override fun findExpiredPayingIds(now: Instant, limit: Int): List<Long> {
        return orderJpaRepository.findExpiredPayingIds(
            now = now,
            legacyCreatedBefore = now.minus(OrderEntity.LEGACY_RESERVATION_LIMIT),
            limit = Limit.of(limit),
        )
    }

    override fun lockPendingIds(userId: Long): List<Long> {
        // 승인 시작은 주문 PK를 먼저 잠그고 상태 인덱스를 고치므로, 여기서도 PK를 먼저 잠가야 같은 사용자의 두 흐름이 교착하지 않습니다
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
            remainingPaid = orderItemUnitJpaRepository.sumActivePaid(orderId),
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

    override fun itemUnits(orderId: Long): List<OrderItemUnit> {
        return orderItemUnitJpaRepository.findAllByOrderIdOrderById(orderId).map { unit -> unit.toDomain() }
    }

    override fun activeItemUnits(orderId: Long): List<OrderItemUnit> {
        return orderItemUnitJpaRepository
            .findAllByOrderIdAndCanceledAtIsNullOrderById(orderId)
            .map { unit -> unit.toDomain() }
    }

    override fun applyDiscounts(discounts: Map<Long, Long>) {
        discounts.forEach { (unitId, discount) ->
            orderItemUnitJpaRepository.applyDiscount(
                id = unitId,
                discount = discount,
            )
        }
    }

    override fun cancelItemUnits(orderId: Long, units: List<OrderItemUnit>, now: Instant) {
        if (units.isEmpty()) {
            return
        }
        val canceled = orderItemUnitJpaRepository.cancel(
            orderId = orderId,
            ids = units.map { unit -> unit.id },
            now = now,
        )
        check(canceled == units.size) { "order $orderId: ${units.size} units to cancel but $canceled were active" }
        val recorded = orderQueryRepository.recordCanceled(
            orderId = orderId,
            unitCount = units.size,
            amount = units.sumOf { unit -> unit.amountAfterDiscount },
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
            amountAfterDiscount = found.amountAfterDiscount,
            activeAttemptId = found.activeAttemptId,
            couponResult = found.couponResult,
            items = orderItemJpaRepository.findAllByOrderIdOrderById(orderId).map { item -> item.toResult() },
            units = orderItemUnitJpaRepository.findAllByOrderIdOrderById(orderId).map { unit -> unit.toResult() },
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
