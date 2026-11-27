package com.daon.commerce.order.cancel.application.dto

import java.time.Instant

data class PgCancelRequest(
    val key: String,
    val attemptId: String,
    val paymentKey: String,
    val amount: Long,
    val reason: String,
    val firstSentAt: Instant,
)
