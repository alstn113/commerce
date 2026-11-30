package com.commerce.order.checkout.presentation.api.dto

import com.commerce.order.checkout.application.dto.CheckoutResult
import java.time.Instant

data class CheckoutResponse(
    val checkoutId: Long,
    val status: String,
    val orderId: Long?,
    val expiresAt: Instant,
    val items: List<CheckoutItemResponse>,
    val totalAmount: Long,
    val coupons: List<ApplicableCouponResponse>,
    val couponsAvailable: Boolean,
    val selectedUserCouponId: Long?,
    val discountAmount: Long,
    val payAmount: Long,
    val priceChanged: Boolean,
    val purchasable: Boolean,
) {
    companion object {
        fun from(result: CheckoutResult): CheckoutResponse {
            return CheckoutResponse(
                checkoutId = result.checkoutId,
                status = result.status,
                orderId = result.orderId,
                expiresAt = result.expiresAt,
                items = result.items.map { item -> CheckoutItemResponse.from(item) },
                totalAmount = result.totalAmount,
                coupons = result.coupons.map { coupon -> ApplicableCouponResponse.from(coupon) },
                couponsAvailable = result.couponsAvailable,
                selectedUserCouponId = result.selectedUserCouponId,
                discountAmount = result.discountAmount,
                payAmount = result.payAmount,
                priceChanged = result.priceChanged,
                purchasable = result.purchasable,
            )
        }
    }
}
