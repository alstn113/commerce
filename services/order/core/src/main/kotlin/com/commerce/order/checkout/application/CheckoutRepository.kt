package com.commerce.order.checkout.application

import com.commerce.order.checkout.domain.Checkout
import com.commerce.order.checkout.domain.CheckoutItem
import java.time.Instant

interface CheckoutRepository {
    fun insert(
        userId: Long,
        items: List<CheckoutItem>,
        expiresAt: Instant,
        now: Instant,
    ): Long

    fun find(checkoutId: Long, userId: Long): Checkout?

    fun lock(checkoutId: Long, userId: Long): Checkout?

    fun markOrdered(checkoutId: Long, orderId: Long): Boolean

    fun selectCoupon(
        checkoutId: Long,
        userId: Long,
        userCouponId: Long?,
        discountAmount: Long,
        now: Instant,
    ): Boolean

    fun purgeExpired(before: Instant, limit: Int): Int
}
