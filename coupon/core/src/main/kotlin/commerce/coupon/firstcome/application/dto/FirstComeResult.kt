package commerce.coupon.firstcome.application.dto

/** 응모 결과. status: ACCEPTED(접수, 발급 전) / ISSUED / REJECTED(DB 한도 초과) */
data class FirstComeResult(val status: String, val userCouponId: Long?)
