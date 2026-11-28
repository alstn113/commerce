package com.daon.commerce.order.cart.presentation.api.dto

import com.daon.commerce.order.cart.application.dto.CartLine

data class CartLineResponse(
    val skuId: Long,
    val productId: Long,
    val name: String,
    val optionSummary: String,
    val price: Long,
    val quantity: Int,
) {
    companion object {
        fun from(line: CartLine): CartLineResponse {
            return CartLineResponse(
                skuId = line.skuId,
                productId = line.productId,
                name = line.name,
                optionSummary = line.optionSummary,
                price = line.price,
                quantity = line.quantity,
            )
        }
    }
}
