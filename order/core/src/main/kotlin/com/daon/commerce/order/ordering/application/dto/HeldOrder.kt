package com.daon.commerce.order.ordering.application.dto

data class HeldOrder(
    val userId: Long,
    val attemptId: String,
    val paymentKey: String,
    val usageId: String?,
    val remainingPaid: Long,
)
