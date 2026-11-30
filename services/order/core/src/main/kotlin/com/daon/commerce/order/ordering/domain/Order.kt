package com.daon.commerce.order.ordering.domain

import java.time.Instant

data class Order(
    val id: Long,
    val userId: Long,
    val status: OrderStatus,
    val total: Long,
    val paid: Long,
    val payDeadline: Instant,
) {
    val isPayable: Boolean
        get() {
            return status == OrderStatus.PENDING
        }

    fun isExpiredAt(now: Instant): Boolean {
        return !payDeadline.isAfter(now)
    }
}
