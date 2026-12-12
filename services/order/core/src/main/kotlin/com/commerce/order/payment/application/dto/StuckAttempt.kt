package com.commerce.order.payment.application.dto

import com.commerce.order.payment.domain.AttemptStatus
import java.time.Instant

data class StuckAttempt(
    val id: String,
    val orderId: Long,
    val paymentKey: String,
    val amount: Long,
    val createdAt: Instant,
    val status: AttemptStatus,
    val updatedAt: Instant,
)
