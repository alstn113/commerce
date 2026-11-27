package commerce.order.outbox.application.port

import commerce.order.outbox.domain.ReserveResult

interface CouponPort {
    fun reserve(
        userCouponId: Long,
        orderId: Long,
        attemptId: String,
        userId: Long,
        finalOrderAmount: Long,
    ): ReserveResult
}
