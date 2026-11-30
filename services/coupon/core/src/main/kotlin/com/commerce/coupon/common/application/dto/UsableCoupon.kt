package com.commerce.coupon.common.application.dto

import com.commerce.coupon.common.domain.DiscountPolicy
import java.time.Instant

data class UsableCoupon(
    val userCouponId: Long,
    val templateId: Long,
    val name: String,
    val expiresAt: Instant,
    val discountPolicy: DiscountPolicy,
)
