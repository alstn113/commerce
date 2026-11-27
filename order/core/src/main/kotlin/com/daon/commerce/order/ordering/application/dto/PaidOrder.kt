package com.daon.commerce.order.ordering.application.dto

import java.time.Instant

data class PaidOrder(
    val attemptId: String,
    val paymentKey: String,
    val usageId: String?,
    val approvedAt: Instant?,
)
