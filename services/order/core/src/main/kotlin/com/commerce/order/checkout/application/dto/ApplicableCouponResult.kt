package com.commerce.order.checkout.application.dto

import java.time.Instant

data class ApplicableCouponResult(
    val userCouponId: Long,
    val name: String,
    val discountType: String,
    val discountValue: Long,
    val maxDiscount: Long?,
    val minOrderAmount: Long,
    val expiresAt: Instant,
    val discountAmount: Long,
    val payAmount: Long,
)
