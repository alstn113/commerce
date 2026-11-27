package com.daon.commerce.order.product.presentation.api.dto

import com.daon.commerce.order.product.application.dto.ProductPageResult

data class ProductListResponse(
    val items: List<ProductResponse>,
    val nextBefore: Long?,
) {
    companion object {
        fun from(result: ProductPageResult): ProductListResponse {
            return ProductListResponse(
                items = result.items.map { item -> ProductResponse.from(item) },
                nextBefore = result.nextCursor,
            )
        }
    }
}
