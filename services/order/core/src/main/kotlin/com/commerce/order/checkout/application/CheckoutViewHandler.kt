package com.commerce.order.checkout.application

import com.commerce.order.checkout.application.dto.ApplicableCouponResult
import com.commerce.order.checkout.application.dto.CheckoutItemResult
import com.commerce.order.checkout.application.dto.CheckoutResult
import com.commerce.order.checkout.domain.Checkout
import com.commerce.order.outbox.application.CouponGateway
import com.commerce.order.outbox.domain.DiscountCalculation
import com.commerce.order.product.application.SkuRepository
import org.springframework.stereotype.Component
import java.time.Clock

@Component
class CheckoutViewHandler(
    private val skuRepository: SkuRepository,
    private val couponGateway: CouponGateway,
    private val clock: Clock,
) {
    fun calculate(checkout: Checkout): DiscountCalculation {
        if (!checkout.isOpenAt(clock.instant())) {
            return DiscountCalculation.Calculated(emptyList())
        }
        return couponGateway.calculate(userId = checkout.userId, orderAmount = checkout.totalAmount)
    }

    fun view(checkout: Checkout, calculation: DiscountCalculation): CheckoutResult {
        val currentSkus = skuRepository
            .findAll(checkout.items.map { item -> item.skuId })
            .associateBy { sku -> sku.id }
        val items = checkout.items.map { item ->
            val sku = currentSkus[item.skuId]
            CheckoutItemResult(
                skuId = item.skuId,
                name = item.productName,
                optionSummary = item.optionSummary,
                unitPrice = item.unitPrice,
                quantity = item.quantity,
                lineAmount = item.lineAmount,
                currentUnitPrice = sku?.price,
                priceChanged = sku != null && sku.price != item.unitPrice,
                purchasable = sku != null && sku.isPurchasable && sku.availableQuantity >= item.quantity,
            )
        }
        return CheckoutResult(
            checkoutId = checkout.id,
            status = checkout.statusAt(clock.instant()),
            orderId = checkout.orderId,
            expiresAt = checkout.expiresAt,
            items = items,
            totalAmount = checkout.totalAmount,
            coupons = applicableCouponsOf(checkout, calculation),
            couponsAvailable = calculation !is DiscountCalculation.Unavailable,
            selectedUserCouponId = checkout.userCouponId,
            discountAmount = checkout.discountAmount,
            payAmount = checkout.payAmount,
            priceChanged = items.any { item -> item.priceChanged },
            purchasable = items.all { item -> item.purchasable },
        )
    }

    private fun applicableCouponsOf(
        checkout: Checkout,
        calculation: DiscountCalculation,
    ): List<ApplicableCouponResult> {
        if (calculation !is DiscountCalculation.Calculated) {
            return emptyList()
        }
        return calculation.coupons
            .filter { coupon -> coupon.discountAmount < checkout.totalAmount }
            .map { coupon ->
                ApplicableCouponResult(
                    userCouponId = coupon.userCouponId,
                    name = coupon.name,
                    discountType = coupon.discountType,
                    discountValue = coupon.discountValue,
                    maxDiscount = coupon.maxDiscount,
                    minOrderAmount = coupon.minOrderAmount,
                    expiresAt = coupon.expiresAt,
                    discountAmount = coupon.discountAmount,
                    payAmount = checkout.totalAmount - coupon.discountAmount,
                )
            }
    }
}
