package com.commerce.order.outbox.application

import com.commerce.order.outbox.domain.ReserveResult

interface CouponGateway {
    fun reserve(
        userCouponId: Long,
        orderId: Long,
        attemptId: String,
        userId: Long,
        finalOrderAmount: Long,
    ): ReserveResult
}
