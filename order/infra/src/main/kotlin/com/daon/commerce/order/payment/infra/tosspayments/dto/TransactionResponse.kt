package com.daon.commerce.order.payment.infra.tosspayments.dto

import java.time.Instant

data class TransactionResponse(
    val transactionKey: String,
    val paymentKey: String,
    val orderId: String,
    val status: String,
    val amount: Long,
    val transactionAt: Instant,
)
