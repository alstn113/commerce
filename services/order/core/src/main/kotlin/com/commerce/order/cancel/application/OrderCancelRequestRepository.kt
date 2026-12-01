package com.commerce.order.cancel.application

import com.commerce.order.cancel.application.dto.OrderCancelRequest
import java.time.Instant

interface OrderCancelRequestRepository {
    fun find(orderId: Long, userId: Long, idempotencyKey: String): OrderCancelRequest?

    fun record(request: OrderCancelRequest, now: Instant)

    fun complete(orderId: Long, idempotencyKey: String, refundAmount: Long)
}
