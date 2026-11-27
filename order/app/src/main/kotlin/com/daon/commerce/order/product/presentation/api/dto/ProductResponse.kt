package com.daon.commerce.order.product.presentation.api.dto

import com.daon.commerce.order.product.application.dto.ProductResult

data class ProductResponse(
    val productId: Long,
    val name: String,
    val category: String,
    val price: Long,
    val soldOut: Boolean,
) {
    companion object {
        fun from(result: ProductResult): ProductResponse {
            return ProductResponse(
                productId = result.id,
                name = result.name,
                category = result.category,
                price = result.price,
                soldOut = result.stock <= 0,
            )
        }
    }
}
