package com.daon.commerce.order.ordering.application.dto

data class PaidOrder(
    val attemptId: String,
    val paymentKey: String,
    val usageId: String?,
)
