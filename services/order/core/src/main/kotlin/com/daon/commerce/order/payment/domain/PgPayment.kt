package com.daon.commerce.order.payment.domain

data class PgPayment(
    val paymentKey: String,
    val outcome: PaymentOutcome?,
    val totalAmount: Long,
    val canceledAmount: Long,
)
