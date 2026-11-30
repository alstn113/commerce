package com.commerce.coupon.usage.application.dto

import com.commerce.coupon.usage.domain.CancelFault
import java.time.Instant

data class RestoreUsageCommand(
    val usageId: String,
    val cancelCompletedAt: Instant,
    val fault: CancelFault,
    val sequence: Int,
)
