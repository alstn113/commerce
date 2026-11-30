package com.commerce.order.checkout.domain

import java.time.Instant

data class Checkout(
    val id: Long,
    val userId: Long,
    val status: CheckoutStatus,
    val items: List<CheckoutItem>,
    val userCouponId: Long?,
    val discountAmount: Long,
    val expiresAt: Instant,
    val orderId: Long?,
) {
    val totalAmount: Long
        get() {
            return items.sumOf { item -> item.lineAmount }
        }

    val payAmount: Long
        get() {
            return totalAmount - discountAmount
        }

    val isOrdered: Boolean
        get() {
            return status == CheckoutStatus.ORDERED
        }

    fun isExpiredAt(now: Instant): Boolean {
        return !expiresAt.isAfter(now)
    }

    fun isOpenAt(now: Instant): Boolean {
        return status == CheckoutStatus.OPEN && !isExpiredAt(now)
    }

    fun statusAt(now: Instant): String {
        if (status == CheckoutStatus.OPEN && isExpiredAt(now)) {
            return EXPIRED
        }
        return status.name
    }

    companion object {
        const val EXPIRED = "EXPIRED"
    }
}
