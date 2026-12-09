package com.commerce.order.product.presentation.api.dto

import com.commerce.order.product.application.dto.ProductDetailResult

data class ProductDetailResponse(
    val productId: Long,
    val name: String,
    val category: String,
    val price: Long,
    val soldOut: Boolean,
    val optionNames: List<String>,
    val skus: List<ProductSkuResponse>,
) {
    companion object {
        fun from(result: ProductDetailResult): ProductDetailResponse {
            return ProductDetailResponse(
                productId = result.product.id,
                name = result.product.name,
                category = result.product.category,
                price = result.product.price,
                soldOut = result.product.availableQuantity <= 0,
                optionNames = result.optionNames,
                skus = result.skus.map { sku -> ProductSkuResponse.from(sku) },
            )
        }
    }
}
