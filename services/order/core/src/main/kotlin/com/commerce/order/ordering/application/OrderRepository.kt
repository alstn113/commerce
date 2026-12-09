package com.commerce.order.ordering.application

import com.commerce.order.common.domain.CancelFault
import com.commerce.order.ordering.application.dto.HeldOrder
import com.commerce.order.ordering.application.dto.OrderLine
import com.commerce.order.ordering.application.dto.OrderListItemResult
import com.commerce.order.ordering.application.dto.OrderResult
import com.commerce.order.ordering.application.dto.PaidOrder
import com.commerce.order.ordering.domain.Order
import com.commerce.order.ordering.domain.OrderItemUnit
import com.commerce.order.ordering.domain.OrderStatus
import java.time.Instant

interface OrderRepository {
    fun insert(
        userId: Long,
        checkoutId: Long,
        paymentStartDeadline: Instant,
        lines: List<OrderLine>,
        now: Instant,
        reservationDeadline: Instant,
    ): Long

    fun lock(orderId: Long, userId: Long? = null): Order?

    fun findUserId(orderId: Long): Long

    fun findResult(orderId: Long): OrderResult?

    fun findPage(
        userId: Long,
        before: Long?,
        status: OrderStatus?,
        limit: Int,
    ): List<OrderListItemResult>

    fun startPaying(
        orderId: Long,
        attemptId: String,
        discount: Long,
        now: Instant,
    ): Boolean

    fun expire(orderId: Long, now: Instant): Boolean

    fun expirePaying(orderId: Long, now: Instant): Boolean

    fun markPaid(orderId: Long, attemptId: String): Boolean

    fun revertToPending(orderId: Long, attemptId: String): Boolean

    fun hold(orderId: Long): Boolean

    fun markCanceled(orderId: Long, completedAt: Instant, fault: CancelFault?)

    fun updateCouponResult(orderId: Long, result: String?)

    fun findExpiredPendingIds(now: Instant, limit: Int): List<Long>

    fun findExpiredPayingIds(now: Instant, limit: Int): List<Long>

    fun lockPendingIds(userId: Long): List<Long>

    fun supersede(orderId: Long): Boolean

    fun orderedQuantities(orderId: Long): Map<Long, Int>

    fun orderedSkuQuantities(orderId: Long): Map<Long, Int>

    fun findHeldIds(): List<Long>

    fun lockPaid(orderId: Long, userId: Long): PaidOrder?

    fun lockHeld(orderId: Long): HeldOrder?

    fun itemUnits(orderId: Long): List<OrderItemUnit>

    fun activeItemUnits(orderId: Long): List<OrderItemUnit>

    fun applyDiscounts(discounts: Map<Long, Long>)

    fun cancelItemUnits(orderId: Long, units: List<OrderItemUnit>, now: Instant)

    fun restockActiveUnits(orderId: Long)
}
