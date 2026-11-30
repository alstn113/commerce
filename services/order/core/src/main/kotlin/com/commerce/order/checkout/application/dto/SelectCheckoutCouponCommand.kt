package com.commerce.order.checkout.application.dto

data class SelectCheckoutCouponCommand(val userId: Long, val checkoutId: Long, val userCouponId: Long?)
