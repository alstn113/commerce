package commerce.coupon.usage.presentation.api.dto

import commerce.coupon.usage.application.dto.ReserveCommand

data class ReserveCouponRequest(val orderId: Long, val paymentAttemptId: String, val userId: Long, val finalOrderAmount: Long) {
    fun toCommand() = ReserveCommand(
        orderId = orderId,
        paymentAttemptId = paymentAttemptId,
        userId = userId,
        finalOrderAmount = finalOrderAmount,
    )
}
