package com.daon.commerce.coupon.issue.presentation.api.dto

import com.daon.commerce.coupon.issue.application.dto.UserCouponResult

data class UserCouponResponse(
    val userCouponId: Long,
    val templateId: Long,
    val status: String,
    val holderAttemptId: String?,
    val expiresAt: String,
    val source: String,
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
            )
        }
    }
}
