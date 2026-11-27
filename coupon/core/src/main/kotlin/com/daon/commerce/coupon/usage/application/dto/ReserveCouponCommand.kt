package com.daon.commerce.coupon.usage.application.dto

data class ReserveCouponCommand(
    val userCouponId: Long,
    val orderId: Long,
    val paymentAttemptId: String,
    val userId: Long,
    val finalOrderAmount: Long,
)
