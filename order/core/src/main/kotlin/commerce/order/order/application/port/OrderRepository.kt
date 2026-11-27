package commerce.order.order.application.port

import commerce.order.cancel.domain.CancelFault
import commerce.order.cart.application.dto.CartLine
import commerce.order.order.application.dto.HeldOrder
import commerce.order.order.application.dto.OrderResult
import commerce.order.order.application.dto.PaidOrder
import commerce.order.order.domain.Order
import commerce.order.order.domain.OrderUnit
import java.time.Instant

interface OrderRepository {
    fun insert(
        userId: Long,
        total: Long,
        payDeadline: Instant,
        lines: List<CartLine>,
        now: Instant,
    ): Long

    fun lock(
        orderId: Long,
        userId: Long? = null,
    ): Order?

    fun userIdOf(orderId: Long): Long

    fun paidAmount(orderId: Long): Long

    fun findResult(orderId: Long): OrderResult?

    fun startPaying(
        orderId: Long,
        attemptId: String,
        discount: Long,
        now: Instant,
    ): Boolean

    fun expire(
        orderId: Long,
        now: Instant,
    ): Boolean

    fun markPaid(
        orderId: Long,
        attemptId: String,
    ): Boolean

    fun revertToPending(
        orderId: Long,
        attemptId: String,
    ): Boolean

    fun hold(orderId: Long): Boolean

    fun markCanceled(
        orderId: Long,
        completedAt: Instant,
        fault: CancelFault?,
    )

    fun setCouponResult(
        orderId: Long,
        result: String?,
    )

    fun expiredPendingIds(now: Instant): List<Long>

    fun pendingIds(userId: Long): List<Long>

    fun supersede(orderId: Long): Boolean

    fun orderedQuantities(orderId: Long): Map<Long, Int>

    fun heldIds(): List<Long>

    fun lockPaid(
        orderId: Long,
        userId: Long,
    ): PaidOrder?

    fun lockHeld(orderId: Long): HeldOrder?

    fun units(orderId: Long): List<OrderUnit>

    fun activeUnits(orderId: Long): List<OrderUnit>

    fun applyDiscounts(discounts: Map<Long, Long>)

    fun cancelUnits(
        unitIds: List<Long>,
        now: Instant,
    )

    fun restockActiveUnits(orderId: Long)
}
