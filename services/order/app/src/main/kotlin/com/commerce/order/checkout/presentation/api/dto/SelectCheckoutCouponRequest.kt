package com.commerce.order.checkout.presentation.api.dto

import com.commerce.order.checkout.application.dto.SelectCheckoutCouponCommand
import jakarta.validation.constraints.Positive

data class SelectCheckoutCouponRequest(
    @field:Positive
    val userCouponId: Long? = null,
) {
    fun toCommand(userId: Long, checkoutId: Long): SelectCheckoutCouponCommand {
        return SelectCheckoutCouponCommand(
            userId = userId,
            checkoutId = checkoutId,
            userCouponId = userCouponId,
        )
    }
}
