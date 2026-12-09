package com.commerce.order.ordering.domain.service

import com.commerce.order.product.domain.Sku

object StockAvailabilityPolicy {
    fun check(requested: Map<Long, Int>, skus: Map<Long, Sku>, returning: Map<Long, Int>): Availability {
        val unavailable = requested.keys.any { skuId -> skus[skuId]?.isPurchasable != true }
        if (unavailable) {
            return Availability.UNAVAILABLE
        }
        val short = requested.any { (skuId, quantity) ->
            skus.getValue(skuId).availableQuantity < quantity.toLong() - (returning[skuId] ?: 0)
        }
        if (short) {
            return Availability.OUT_OF_STOCK
        }
        return Availability.AVAILABLE
    }

    enum class Availability {
        AVAILABLE,
        UNAVAILABLE,
        OUT_OF_STOCK,
    }
}
