package com.commerce.coupon.firstcome.application.dto

import com.commerce.coupon.firstcome.domain.FirstComeEntryStatus

data class FirstComeResult(val status: FirstComeEntryStatus, val userCouponId: Long?)
