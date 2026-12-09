package com.commerce.order.product.application.dto

import com.commerce.order.product.domain.Sku

data class ProductSkuResult(
    val skuId: Long,
    val firstOptionValue: String,
    val secondOptionValue: String,
    val price: Long,
    val soldOut: Boolean,
) {
    companion object {
        fun from(sku: Sku): ProductSkuResult {
            return ProductSkuResult(
                skuId = sku.id,
                firstOptionValue = sku.firstOptionValue,
                secondOptionValue = sku.secondOptionValue,
                price = sku.price,
                soldOut = sku.availableQuantity <= 0,
            )
        }
    }
}
