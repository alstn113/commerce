package com.commerce.coupon.usage.presentation.api.dto

import com.commerce.coupon.usage.application.dto.ReserveCouponCommand

data class ReserveCouponRequest(
    val orderId: Long,
    val paymentAttemptId: String,
    val userId: Long,
    val finalOrderAmount: Long,
) {
    fun toCommand(userCouponId: Long): ReserveCouponCommand {
        return ReserveCouponCommand(
            userCouponId = userCouponId,
            orderId = orderId,
            paymentAttemptId = paymentAttemptId,
            userId = userId,
            finalOrderAmount = finalOrderAmount,
        )
    }
}
