package com.daon.commerce.order.cart.presentation.api.dto

import com.daon.commerce.order.cart.application.dto.AddCartItemCommand

data class AddCartItemRequest(val quantity: Int) {
    fun toCommand(userId: Long, skuId: Long): AddCartItemCommand {
        return AddCartItemCommand(
            userId = userId,
            skuId = skuId,
            quantity = quantity,
        )
    }
}
