package com.commerce.order.outbox.domain

import java.time.Instant

data class ApplicableCoupon(
    val userCouponId: Long,
    val name: String,
    val discountType: String,
    val discountValue: Long,
    val maxDiscount: Long?,
    val minOrderAmount: Long,
    val expiresAt: Instant,
    val discountAmount: Long,
)
