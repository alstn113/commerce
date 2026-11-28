package com.daon.commerce.order.ordering.application.dto

import java.time.Instant

data class OrderListItemResult(
    val orderId: Long,
    val status: String,
    val totalAmount: Long,
    val discountAmount: Long,
    val paidAmount: Long,
    val canceledAmount: Long,
    val canceledUnitCount: Int,
    val itemCount: Int,
    val representativeName: String,
    val createdAt: Instant,
)
