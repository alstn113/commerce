package com.commerce.order.outbox.application

import com.commerce.order.outbox.domain.CouponCommand

interface CouponCommandPublisher {
    fun publish(
        commandId: Long,
        orderId: Long,
        usageId: String,
        command: CouponCommand,
    )
}
