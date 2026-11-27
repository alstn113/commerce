package com.daon.commerce.order.ordering.domain.service

object StockAvailabilityPolicy {
    fun canFulfill(
        requested: Map<Long, Int>,
        stock: Map<Long, Int>,
        returning: Map<Long, Int>,
    ): Boolean {
        return requested.all { (productId, quantity) ->
            (stock[productId] ?: 0) + (returning[productId] ?: 0) >= quantity
        }
    }
}
