package com.daon.commerce.order.product.presentation.api.dto

import com.daon.commerce.order.product.application.dto.DisplayProductResult
import com.daon.commerce.order.product.domain.ProductStatus

data class InternalDisplayProductResponse(
    val productId: Long,
    val name: String,
    val price: Long,
    val status: ProductStatus,
    val purchasable: Boolean,
    val version: Long,
) {
    companion object {
        fun from(result: DisplayProductResult): InternalDisplayProductResponse {
            return InternalDisplayProductResponse(
                productId = result.productId,
                name = result.name,
                price = result.price,
                status = result.status,
                purchasable = result.purchasable,
                version = result.version,
            )
        }
    }
}
