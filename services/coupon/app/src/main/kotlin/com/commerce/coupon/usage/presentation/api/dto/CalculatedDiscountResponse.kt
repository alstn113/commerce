package com.commerce.coupon.usage.presentation.api.dto

import com.commerce.coupon.usage.application.dto.CalculatedDiscountResult

data class CalculatedDiscountResponse(
    val userCouponId: Long,
    val templateId: Long,
    val name: String,
    val discountType: String,
    val discountValue: Long,
    val maxDiscount: Long?,
    val minOrderAmount: Long,
    val expiresAt: String,
    val discountAmount: Long,
) {
    companion object {
        fun from(result: CalculatedDiscountResult): CalculatedDiscountResponse {
            return CalculatedDiscountResponse(
                userCouponId = result.userCouponId,
                templateId = result.templateId,
                name = result.name,
                discountType = result.discountType,
                discountValue = result.discountValue,
                maxDiscount = result.maxDiscount,
                minOrderAmount = result.minOrderAmount,
                expiresAt = result.expiresAt.toString(),
                discountAmount = result.discountAmount,
            )
        }
    }
}
