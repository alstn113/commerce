package com.commerce.coupon.usage.application.dto

import com.commerce.coupon.usage.domain.UsageStatus

data class UsageHistoryResult(
    val usageId: String,
    val status: UsageStatus,
    val discountAmount: Long?,
    val commands: List<CommandLogRecord>,
)
