package com.commerce.coupon.usage.application.dto

import com.commerce.coupon.usage.domain.ReleaseReason

data class ReleaseUsageCommand(val usageId: String, val reason: ReleaseReason, val sequence: Int)
