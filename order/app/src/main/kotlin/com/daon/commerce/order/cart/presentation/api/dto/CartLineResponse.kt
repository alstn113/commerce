package com.daon.commerce.order.cart.presentation.api.dto

import com.daon.commerce.order.cart.application.dto.CartLine

data class CartLineResponse(
    val productId: Long,
    val name: String,
    val price: Long,
    val quantity: Int,
) {
    companion object {
        fun from(line: CartLine): CartLineResponse {
            return CartLineResponse(
                productId = line.productId,
                name = line.name,
                price = line.price,
                quantity = line.quantity,
            )
        }
    }
}
