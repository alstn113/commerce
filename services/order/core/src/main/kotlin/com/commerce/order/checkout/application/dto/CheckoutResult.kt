package com.commerce.order.checkout.application.dto

import java.time.Instant

data class CheckoutResult(
    val checkoutId: Long,
    val status: String,
    val orderId: Long?,
    val expiresAt: Instant,
    val items: List<CheckoutItemResult>,
    val totalAmount: Long,
    val coupons: List<ApplicableCouponResult>,
    val couponsAvailable: Boolean,
    val selectedUserCouponId: Long?,
    val discountAmount: Long,
    val payAmount: Long,
    val priceChanged: Boolean,
    val purchasable: Boolean,
)
