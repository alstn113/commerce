package commerce.coupon.firstcome.presentation.api.dto

import commerce.coupon.firstcome.application.dto.FirstComeResult

data class FirstComeEntryResponse(
    val status: String,
    val userCouponId: Long?,
) {
    companion object {
        fun from(result: FirstComeResult): FirstComeEntryResponse {
            return FirstComeEntryResponse(status = result.status, userCouponId = result.userCouponId)
        }
    }
}
