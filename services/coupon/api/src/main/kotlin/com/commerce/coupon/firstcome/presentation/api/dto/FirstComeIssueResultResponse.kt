package com.commerce.coupon.firstcome.presentation.api.dto

import com.commerce.coupon.firstcome.application.dto.FirstComeIssueResult

data class FirstComeIssueResultResponse(val status: String, val userCouponId: Long?) {
    companion object {
        fun from(result: FirstComeIssueResult): FirstComeIssueResultResponse {
            return FirstComeIssueResultResponse(status = result.status.name, userCouponId = result.userCouponId)
        }
    }
}
