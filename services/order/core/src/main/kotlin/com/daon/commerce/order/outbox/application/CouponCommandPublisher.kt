package com.daon.commerce.order.outbox.application

import com.daon.commerce.order.outbox.domain.CouponCommand

interface CouponCommandPublisher {
    fun publish(
        commandId: Long,
        orderId: Long,
        usageId: String,
        command: CouponCommand,
    )
}
