package com.commerce.order.outbox.domain

data class CouponCommandReference(
    val commandId: Long,
    val orderId: Long,
    val usageId: String,
    val type: CouponCommandType,
)
