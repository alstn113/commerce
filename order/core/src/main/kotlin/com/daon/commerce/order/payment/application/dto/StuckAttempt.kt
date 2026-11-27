package com.daon.commerce.order.payment.application.dto

import java.time.Instant

data class StuckAttempt(
    val id: String,
    val orderId: Long,
    val paymentKey: String,
    val amount: Long,
    val createdAt: Instant,
)
