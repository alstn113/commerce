package com.commerce.order.cart.presentation.api.dto

import com.commerce.order.cart.application.dto.ChangeCartItemQuantityCommand

data class ChangeCartItemQuantityRequest(val quantity: Int) {
    fun toCommand(userId: Long, skuId: Long): ChangeCartItemQuantityCommand {
        return ChangeCartItemQuantityCommand(
            userId = userId,
            skuId = skuId,
            quantity = quantity,
        )
    }
}
