package com.daon.commerce.order.outbox.application

import com.daon.commerce.order.outbox.domain.ReserveResult

interface CouponGateway {
    fun reserve(
        userCouponId: Long,
        orderId: Long,
        attemptId: String,
        userId: Long,
        finalOrderAmount: Long,
    ): ReserveResult
}
