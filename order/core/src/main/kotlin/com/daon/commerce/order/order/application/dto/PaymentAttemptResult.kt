package com.daon.commerce.order.order.application.dto

data class PaymentAttemptResult(
    val attemptId: String,
    val status: String,
    val usageId: String?,
    val amount: Long?,
)
