package com.daon.commerce.order.outbox.infra.coupon.dto

data class ReserveCouponRequest(
    val orderId: Long,
    val paymentAttemptId: String,
    val userId: Long,
    val finalOrderAmount: Long,
)
