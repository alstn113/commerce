package commerce.coupon.application.dto

data class ReserveCommand(val orderId: Long, val paymentAttemptId: String, val userId: Long, val finalOrderAmount: Long)
