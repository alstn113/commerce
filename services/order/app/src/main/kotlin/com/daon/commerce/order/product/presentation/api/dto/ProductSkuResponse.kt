package com.daon.commerce.order.product.presentation.api.dto

import com.daon.commerce.order.product.application.dto.ProductSkuResult

data class ProductSkuResponse(
    val skuId: Long,
    val firstOptionValue: String,
    val secondOptionValue: String,
    val price: Long,
    val soldOut: Boolean,
) {
    companion object {
        fun from(result: ProductSkuResult): ProductSkuResponse {
            return ProductSkuResponse(
                skuId = result.skuId,
                firstOptionValue = result.firstOptionValue,
                secondOptionValue = result.secondOptionValue,
                price = result.price,
                soldOut = result.soldOut,
            )
        }
    }
}
