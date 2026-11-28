package com.daon.commerce.order.ordering.application.port

import com.daon.commerce.order.common.domain.CancelFault
import com.daon.commerce.order.ordering.application.dto.HeldOrder
import com.daon.commerce.order.ordering.application.dto.OrderLine
import com.daon.commerce.order.ordering.application.dto.OrderListItemResult
import com.daon.commerce.order.ordering.application.dto.OrderResult
import com.daon.commerce.order.ordering.application.dto.PaidOrder
import com.daon.commerce.order.ordering.domain.Order
import com.daon.commerce.order.ordering.domain.OrderStatus
import com.daon.commerce.order.ordering.domain.OrderUnit
import java.time.Instant

interface OrderRepository {
    fun insert(
        userId: Long,
        total: Long,
        payDeadline: Instant,
        lines: List<OrderLine>,
        now: Instant,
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

    fun markPaid(orderId: Long, attemptId: String): Boolean

    fun revertToPending(orderId: Long, attemptId: String): Boolean

    fun hold(orderId: Long): Boolean

    fun markCanceled(orderId: Long, completedAt: Instant, fault: CancelFault?)

    fun updateCouponResult(orderId: Long, result: String?)

    fun findExpiredPendingIds(now: Instant, limit: Int): List<Long>

    fun lockPendingIds(userId: Long): List<Long>

    fun supersede(orderId: Long): Boolean

    fun orderedQuantities(orderId: Long): Map<Long, Int>

    fun orderedSkuQuantities(orderId: Long): Map<Long, Int>

    fun findHeldIds(): List<Long>

    fun lockPaid(orderId: Long, userId: Long): PaidOrder?

    fun lockHeld(orderId: Long): HeldOrder?

    fun units(orderId: Long): List<OrderUnit>

    fun activeUnits(orderId: Long): List<OrderUnit>

    fun applyDiscounts(discounts: Map<Long, Long>)

    fun cancelUnits(orderId: Long, units: List<OrderUnit>, now: Instant)

    fun restockActiveUnits(orderId: Long)
}
