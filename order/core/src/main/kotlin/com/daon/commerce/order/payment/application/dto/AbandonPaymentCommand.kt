package com.daon.commerce.order.payment.application.dto

data class AbandonPaymentCommand(
    val orderId: Long,
    val userId: Long,
    val attemptId: String,
)
