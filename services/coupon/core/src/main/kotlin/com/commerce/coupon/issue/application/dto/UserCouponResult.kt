package com.commerce.coupon.issue.application.dto

import java.time.Instant

data class UserCouponResult(
    val userCouponId: Long,
    val templateId: Long,
    val status: String,
    val holderAttemptId: String?,
    val expiresAt: Instant,
    val source: String,
    val name: String,
    val discountType: String,
    val discountValue: Long,
    val maxDiscount: Long?,
    val minOrderAmount: Long,
)
