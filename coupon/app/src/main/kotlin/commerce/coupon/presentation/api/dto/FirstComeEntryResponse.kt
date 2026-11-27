package commerce.coupon.presentation.api.dto

import commerce.coupon.application.dto.FirstComeResult

data class FirstComeEntryResponse(val status: String, val userCouponId: Long?) {
    companion object {
        fun from(result: FirstComeResult) = FirstComeEntryResponse(result.status, result.userCouponId)
    }
}
