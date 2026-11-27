package com.daon.commerce.order.outbox.application.port

import com.daon.commerce.order.outbox.domain.CouponCommand

interface CouponCommandPublishPort {
    fun publish(
        commandId: Long,
        orderId: Long,
        usageId: String,
        command: CouponCommand,
    )
}
