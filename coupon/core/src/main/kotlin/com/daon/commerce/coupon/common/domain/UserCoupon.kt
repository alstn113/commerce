package com.daon.commerce.coupon.common.domain

import java.time.Instant

data class UserCoupon(
    val id: Long,
    val userId: Long,
    val templateId: Long,
    val status: UserCouponStatus,
    val holderAttemptId: String?,
    val expiresAt: Instant,
    val source: CouponSource,
)
