package com.commerce.coupon.common.application.dto

import com.commerce.coupon.common.domain.DiscountPolicy

data class ReservableCoupon(val userId: Long, val discountPolicy: DiscountPolicy)
