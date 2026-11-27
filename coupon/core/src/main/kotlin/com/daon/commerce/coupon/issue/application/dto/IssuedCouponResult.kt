package com.daon.commerce.coupon.issue.application.dto

import java.time.Instant

data class IssuedCouponResult(
    val userCouponId: Long,
    val expiresAt: Instant,
)
