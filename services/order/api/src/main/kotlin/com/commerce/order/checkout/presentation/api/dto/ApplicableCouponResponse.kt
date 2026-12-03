package com.commerce.order.checkout.presentation.api.dto

import com.commerce.order.checkout.application.dto.ApplicableCouponResult
import java.time.Instant

data class ApplicableCouponResponse(
    val userCouponId: Long,
    val name: String,
    val discountType: String,
    val discountValue: Long,
    val maxDiscount: Long?,
    val minOrderAmount: Long,
    val expiresAt: Instant,
    val discountAmount: Long,
    val payAmount: Long,
) {
    companion object {
        fun from(result: ApplicableCouponResult): ApplicableCouponResponse {
            return ApplicableCouponResponse(
                userCouponId = result.userCouponId,
                name = result.name,
                discountType = result.discountType,
                discountValue = result.discountValue,
                maxDiscount = result.maxDiscount,
                minOrderAmount = result.minOrderAmount,
                expiresAt = result.expiresAt,
                discountAmount = result.discountAmount,
                payAmount = result.payAmount,
            )
        }
    }
}
