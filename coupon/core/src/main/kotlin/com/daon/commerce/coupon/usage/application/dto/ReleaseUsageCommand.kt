package com.daon.commerce.coupon.usage.application.dto

import com.daon.commerce.coupon.usage.domain.ReleaseReason

data class ReleaseUsageCommand(
    val usageId: String,
    val reason: ReleaseReason,
    val sequence: Int,
)
