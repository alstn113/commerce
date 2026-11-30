package com.daon.commerce.order.payment.infra.tosspayments.dto

data class PaymentLookupResponse(
    val paymentKey: String,
    val orderId: String,
    val status: String,
    val totalAmount: Long,
    val balanceAmount: Long,
)
