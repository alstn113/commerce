package com.daon.commerce.order.payment.presentation.api.dto

data class DevAuthenticateRequest(
    val orderId: String,
    val amount: Long,
)
