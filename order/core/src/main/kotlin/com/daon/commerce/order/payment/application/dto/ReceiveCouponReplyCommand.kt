package com.daon.commerce.order.payment.application.dto

import com.daon.commerce.order.outbox.domain.CouponCommandType
import com.daon.commerce.order.outbox.domain.CouponReply

data class ReceiveCouponReplyCommand(
    val commandId: Long,
    val orderId: Long,
    val usageId: String,
    val type: CouponCommandType,
    val reply: CouponReply,
)
