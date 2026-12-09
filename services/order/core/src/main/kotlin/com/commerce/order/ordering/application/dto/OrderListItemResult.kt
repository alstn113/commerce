package com.commerce.order.ordering.application.dto

import java.time.Instant

data class OrderListItemResult(
    val orderId: Long,
    val status: String,
    val totalAmount: Long,
    val discountAmount: Long,
    val amountAfterDiscount: Long,
    val canceledAmount: Long,
    val canceledUnitCount: Int,
    val lineItemCount: Int,
    val representativeName: String,
    val createdAt: Instant,
)
