package com.commerce.order.cart.presentation.api.dto

import com.commerce.order.cart.application.dto.AddCartItemCommand
import jakarta.validation.constraints.Positive

data class AddCartItemRequest(@field:Positive val quantity: Int) {
    fun toCommand(userId: Long, skuId: Long): AddCartItemCommand {
        return AddCartItemCommand(
            userId = userId,
            skuId = skuId,
            quantity = quantity,
        )
    }
}
