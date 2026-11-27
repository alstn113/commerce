package com.daon.commerce.coupon.usage.application.dto

import com.daon.commerce.coupon.usage.domain.UsageStatus
import java.time.Instant

data class UsageCommandResult(
    val outcome: UsageOutcome,
    val usageId: String? = null,
    val discountAmount: Long? = null,
    val reservedDiscount: Long? = null,
    val usageStatus: UsageStatus? = null,
    val holderAttemptId: String? = null,
    val compensationCouponId: Long? = null,
    val expiresAt: Instant? = null,
    val tombstone: Boolean = false,
    val replayed: Boolean = false,
)
