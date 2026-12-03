package com.commerce.order.checkout.presentation.api.dto

import com.commerce.order.checkout.application.dto.PlaceCheckoutOrderCommand
import jakarta.validation.constraints.Positive

data class PlaceCheckoutOrderRequest(
    @field:Positive
    val expectedAmount: Long,
) {
    fun toCommand(userId: Long, checkoutId: Long): PlaceCheckoutOrderCommand {
        return PlaceCheckoutOrderCommand(
            userId = userId,
            checkoutId = checkoutId,
            expectedAmount = expectedAmount,
        )
    }
}
