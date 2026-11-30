package com.daon.commerce.order.cart.application.dto

import com.daon.commerce.order.cart.domain.CartUnavailableReason

data class CartLine(
    val skuId: Long,
    val productId: Long,
    val name: String,
    val optionSummary: String,
    val price: Long,
    val quantity: Int,
    val unavailableReason: CartUnavailableReason?,
) {
    val purchasable: Boolean
        get() {
            return unavailableReason == null
        }
}
