package com.commerce.order.checkout.presentation.api.dto

import com.commerce.order.checkout.application.dto.CreateCheckoutCommand

data class CreateCheckoutRequest(val skuIds: List<Long>) {
    fun toCommand(userId: Long): CreateCheckoutCommand {
        return CreateCheckoutCommand(
            userId = userId,
            skuIds = skuIds.toSet(),
        )
    }
}
