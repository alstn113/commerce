package com.daon.commerce.order.cart.application.port

import com.daon.commerce.order.cart.application.dto.CartEntry
import com.daon.commerce.order.cart.application.dto.CartLine

interface CartRepository {
    fun add(userId: Long, skuId: Long, quantity: Int)

    fun setQuantity(userId: Long, skuId: Long, quantity: Int)

    fun remove(userId: Long, skuId: Long)

    fun lines(userId: Long): List<CartLine>

    fun lockEntries(userId: Long): List<CartEntry>

    fun removePurchased(userId: Long, quantities: Map<Long, Int>)
}
