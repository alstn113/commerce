package com.daon.commerce.order.payment.domain

import java.time.Instant

data class InternalPayment(
    val attemptId: String,
    val status: AttemptStatus,
    val approvedAt: Instant?,
    val amount: Long?,
    val canceledAmount: Long,
)
