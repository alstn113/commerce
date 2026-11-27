package com.daon.commerce.coupon.usage.application.dto

import com.daon.commerce.coupon.usage.domain.UsageCommandType

data class PublishUsageResultCommand(
    val commandId: Long,
    val orderId: Long,
    val usageId: String,
    val type: UsageCommandType,
    val result: UsageCommandResult,
)
