package com.daon.commerce.coupon.firstcome.application.dto

import com.daon.commerce.coupon.firstcome.domain.FirstComeEntryStatus

data class FirstComeResult(
    val status: FirstComeEntryStatus,
    val userCouponId: Long?,
)
