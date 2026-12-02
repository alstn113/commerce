package com.commerce.coupon.common.application.dto

import com.commerce.coupon.common.domain.DiscountPolicy
import com.commerce.coupon.common.domain.UserCoupon

// 왜: 내 쿠폰 목록은 쿠폰 행만으로는 이름·할인을 못 보여 줘서 템플릿 값을 같이 읽는다
data class OwnedCoupon(val coupon: UserCoupon, val name: String, val discountPolicy: DiscountPolicy)
