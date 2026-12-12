package com.commerce.order.payment.application.dto

import java.time.Instant

data class ExpiredOrderPaymentRecovery(
    val attemptId: String,
    val orderId: Long,
    val approvedAt: Instant?,
    val missingChecks: Int,
)
