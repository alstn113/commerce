package com.commerce.order.checkout.application

import com.commerce.order.checkout.application.dto.CheckoutResult
import com.commerce.order.checkout.application.dto.SelectCheckoutCouponCommand
import com.commerce.order.checkout.application.exception.CheckoutAlreadyOrderedException
import com.commerce.order.checkout.application.exception.CheckoutCouponUnavailableException
import com.commerce.order.checkout.application.exception.CheckoutExpiredException
import com.commerce.order.checkout.application.exception.CheckoutNotFoundException
import com.commerce.order.checkout.application.exception.CouponNotApplicableException
import com.commerce.order.checkout.domain.Checkout
import com.commerce.order.outbox.domain.DiscountCalculation
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Instant

@Service
class SelectCheckoutCouponService(
    private val checkoutRepository: CheckoutRepository,
    private val checkoutViewHandler: CheckoutViewHandler,
    private val clock: Clock,
) {
    operator fun invoke(command: SelectCheckoutCouponCommand): CheckoutResult {
        val checkout = findOpen(command, clock.instant())
        val calculation = checkoutViewHandler.calculate(checkout)
        val discountAmount = discountOf(command.userCouponId, checkout, calculation)
        val selected = checkoutRepository.selectCoupon(
            checkoutId = command.checkoutId,
            userId = command.userId,
            userCouponId = command.userCouponId,
            discountAmount = discountAmount,
            now = clock.instant(),
        )
        if (!selected) {
            findOpen(command, clock.instant())
            error("checkout ${command.checkoutId} coupon selection not applied")
        }
        val updated = checkout.copy(userCouponId = command.userCouponId, discountAmount = discountAmount)
        return checkoutViewHandler.view(updated, calculation)
    }

    private fun findOpen(command: SelectCheckoutCouponCommand, now: Instant): Checkout {
        val checkout = checkoutRepository.find(
            checkoutId = command.checkoutId,
            userId = command.userId,
        ) ?: throw CheckoutNotFoundException()
        if (checkout.isOrdered) {
            throw CheckoutAlreadyOrderedException()
        }
        if (checkout.isExpiredAt(now)) {
            throw CheckoutExpiredException()
        }
        return checkout
    }

    private fun discountOf(userCouponId: Long?, checkout: Checkout, calculation: DiscountCalculation): Long {
        if (userCouponId == null) {
            return 0
        }
        if (calculation !is DiscountCalculation.Calculated) {
            throw CheckoutCouponUnavailableException()
        }
        val coupon = calculation.coupons.firstOrNull { applicable ->
            applicable.userCouponId == userCouponId && applicable.discountAmount < checkout.totalAmount
        } ?: throw CouponNotApplicableException()
        return coupon.discountAmount
    }
}
