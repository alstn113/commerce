package commerce.coupon.firstcome.application.dto

import commerce.coupon.firstcome.domain.FirstComeEntryStatus

data class FirstComeResult(
    val status: FirstComeEntryStatus,
    val userCouponId: Long?,
)
