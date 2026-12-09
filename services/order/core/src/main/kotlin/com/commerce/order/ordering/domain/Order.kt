package com.commerce.order.ordering.domain

import java.time.Instant

data class Order(
    val id: Long,
    val userId: Long,
    val status: OrderStatus,
    val total: Long,
    val amountAfterDiscount: Long,
    val paymentStartDeadline: Instant,
    val reservationDeadline: Instant = paymentStartDeadline,
    val activeAttemptId: String? = null,
) {
    val isPayable: Boolean
        get() {
            return status == OrderStatus.PENDING
        }

    fun hasPaymentStartDeadlineElapsed(now: Instant): Boolean {
        return !paymentStartDeadline.isAfter(now)
    }
}
