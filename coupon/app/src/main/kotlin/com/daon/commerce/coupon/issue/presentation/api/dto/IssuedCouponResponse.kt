package com.daon.commerce.coupon.issue.presentation.api.dto

import com.daon.commerce.coupon.issue.application.dto.IssuedCouponResult

data class IssuedCouponResponse(
    val userCouponId: Long,
    val expiresAt: String,
) {
    companion object {
        fun from(result: IssuedCouponResult): IssuedCouponResponse {
            return IssuedCouponResponse(userCouponId = result.userCouponId, expiresAt = result.expiresAt.toString())
        }
    }
}
