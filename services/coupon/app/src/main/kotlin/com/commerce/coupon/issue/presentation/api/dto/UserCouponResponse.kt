package com.commerce.coupon.issue.presentation.api.dto

import com.commerce.coupon.issue.application.dto.UserCouponResult

data class UserCouponResponse(
    val userCouponId: Long,
    val templateId: Long,
    val status: String,
    val holderAttemptId: String?,
    val expiresAt: String,
    val source: String,
    val name: String,
    val discountType: String,
    val discountValue: Long,
    val maxDiscount: Long?,
    val minOrderAmount: Long,
) {
    companion object {
        fun from(result: UserCouponResult): UserCouponResponse {
            return UserCouponResponse(
                userCouponId = result.userCouponId,
                templateId = result.templateId,
                status = result.status,
                holderAttemptId = result.holderAttemptId,
                expiresAt = result.expiresAt.toString(),
                source = result.source,
                name = result.name,
                discountType = result.discountType,
                discountValue = result.discountValue,
                maxDiscount = result.maxDiscount,
                minOrderAmount = result.minOrderAmount,
            )
        }
    }
}
