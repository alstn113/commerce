package com.commerce.order.outbox.domain

sealed class DiscountCalculation {
    data class Calculated(val coupons: List<ApplicableCoupon>) : DiscountCalculation()

    object Unavailable : DiscountCalculation()
}
