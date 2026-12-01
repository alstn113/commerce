package com.commerce.order.cancel.application.dto

data class OrderCancelRequest(
    val orderId: Long,
    val userId: Long,
    val idempotencyKey: String,
    val fingerprint: String,
    val unitIds: List<Long>,
    val refundAmount: Long?,
)
