package com.commerce.coupon.usage.application.dto

import java.time.Instant

data class CalculatedDiscountResult(
    val userCouponId: Long,
    val templateId: Long,
    val name: String,
    val discountType: String,
    val discountValue: Long,
    val maxDiscount: Long?,
    val minOrderAmount: Long,
    val expiresAt: Instant,
    val discountAmount: Long,
)
