package com.daon.commerce.order.payment.application.dto

data class PreparePaymentCommand(
    val orderId: Long,
    val userId: Long,
    val userCouponId: Long?,
)
