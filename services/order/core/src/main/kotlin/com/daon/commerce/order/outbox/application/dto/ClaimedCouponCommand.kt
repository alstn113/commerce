package com.daon.commerce.order.outbox.application.dto

import com.daon.commerce.order.outbox.domain.CouponCommand

data class ClaimedCouponCommand(
    val id: Long,
    val orderId: Long,
    val usageId: String,
    val command: CouponCommand?,
    val attempts: Int,
    val unreadable: String? = null,
)
