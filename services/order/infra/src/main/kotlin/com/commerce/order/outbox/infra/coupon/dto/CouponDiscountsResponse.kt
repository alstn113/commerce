package com.commerce.order.outbox.infra.coupon.dto

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import java.time.Instant

@JsonIgnoreProperties(ignoreUnknown = true)
data class CouponDiscountsResponse(val coupons: List<Coupon> = emptyList()) {
    @JsonIgnoreProperties(ignoreUnknown = true)
    data class Coupon(
        val userCouponId: Long,
        val name: String,
        val discountType: String,
        val discountValue: Long,
        val maxDiscount: Long? = null,
        val minOrderAmount: Long,
        val expiresAt: Instant,
        val discountAmount: Long,
    )
}
