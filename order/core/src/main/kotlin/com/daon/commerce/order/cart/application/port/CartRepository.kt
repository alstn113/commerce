package com.daon.commerce.order.cart.application.port

import com.daon.commerce.order.cart.application.dto.CartLine

interface CartRepository {
    fun add(
        userId: Long,
        productId: Long,
        quantity: Int,
    )

    fun setQuantity(
        userId: Long,
        productId: Long,
        quantity: Int,
    )

    fun remove(
        userId: Long,
        productId: Long,
    )

    fun lines(userId: Long): List<CartLine>

    fun lockLines(userId: Long): List<CartLine>

    fun clear(userId: Long)

    fun removePurchased(
        userId: Long,
        quantities: Map<Long, Int>,
    )
}
