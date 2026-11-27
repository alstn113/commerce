package com.daon.commerce.coupon.usage.application.dto

import com.daon.commerce.coupon.usage.domain.CancelFault
import java.time.Instant

data class RestoreUsageCommand(
    val usageId: String,
    val cancelCompletedAt: Instant,
    val fault: CancelFault,
    val sequence: Int,
)
