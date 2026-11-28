package com.daon.commerce.order.cart.presentation.api.dto

import com.daon.commerce.order.cart.application.dto.CartLine
import com.daon.commerce.order.cart.domain.CartUnavailableReason

data class CartLineResponse(
    val skuId: Long,
    val productId: Long,
    val name: String,
    val optionSummary: String,
    val price: Long,
    val quantity: Int,
    val purchasable: Boolean,
    val unavailableReason: CartUnavailableReason?,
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
                purchasable = line.purchasable,
                unavailableReason = line.unavailableReason,
            )
        }
    }
}
