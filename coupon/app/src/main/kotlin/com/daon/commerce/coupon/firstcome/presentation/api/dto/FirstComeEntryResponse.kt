package com.daon.commerce.coupon.firstcome.presentation.api.dto

import com.daon.commerce.coupon.firstcome.application.dto.FirstComeResult
import com.daon.commerce.coupon.firstcome.domain.FirstComeEntryStatus

data class FirstComeEntryResponse(
    val status: String,
    val userCouponId: Long?,
) {
    companion object {
        fun from(result: FirstComeResult): FirstComeEntryResponse {
            val status = if (result.status == FirstComeEntryStatus.ACCEPTED) PENDING else result.status.name
            return FirstComeEntryResponse(status = status, userCouponId = result.userCouponId)
        }

        private const val PENDING = "PENDING"
    }
}
