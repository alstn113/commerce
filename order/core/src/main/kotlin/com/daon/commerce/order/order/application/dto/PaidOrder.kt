package com.daon.commerce.order.order.application.dto

data class PaidOrder(
    val attemptId: String,
    val paymentKey: String,
    val usageId: String?,
)
