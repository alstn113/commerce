package com.commerce.order.ordering.application.dto

import java.time.Instant

data class HeldOrder(
    val userId: Long,
    val attemptId: String,
    val paymentKey: String,
    val usageId: String?,
    val remainingPaid: Long,
    val approvedAmount: Long?,
    val approvedAt: Instant?,
)
