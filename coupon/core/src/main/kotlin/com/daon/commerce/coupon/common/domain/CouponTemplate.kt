package com.daon.commerce.coupon.common.domain

import java.time.Duration
import java.time.Instant

data class CouponTemplate(
    val id: Long,
    val discountPolicy: DiscountPolicy,
    val maxIssueCount: Int,
    val validDays: Int,
    val firstCome: Boolean = false,
) {
    fun expiresAt(issuedAt: Instant): Instant {
        return issuedAt.plus(Duration.ofDays(validDays.toLong()))
    }
}
