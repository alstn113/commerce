package com.daon.commerce.order.payment.application.dto

data class ConfirmPaymentCommand(
    val orderId: Long,
    val userId: Long,
    val attemptId: String,
    val paymentKey: String,
    val amount: Long,
)
