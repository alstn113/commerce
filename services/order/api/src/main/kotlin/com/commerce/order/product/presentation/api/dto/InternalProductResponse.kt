package com.commerce.order.product.presentation.api.dto

import com.commerce.order.product.application.dto.ProductResult
import com.commerce.order.product.domain.ProductStatus

data class InternalProductResponse(
    val productId: Long,
    val name: String,
    val category: String,
    val price: Long,
    val stock: Long,
    val status: ProductStatus,
    val version: Long,
) {
    companion object {
        fun from(result: ProductResult): InternalProductResponse {
            return InternalProductResponse(
                productId = result.id,
                name = result.name,
                category = result.category,
                price = result.price,
                stock = result.availableQuantity,
                status = result.status,
                version = result.version,
            )
        }
    }
}
