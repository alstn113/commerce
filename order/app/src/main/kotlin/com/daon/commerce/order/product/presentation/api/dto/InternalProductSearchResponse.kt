package com.daon.commerce.order.product.presentation.api.dto

import com.daon.commerce.order.product.application.dto.ProductPageResult

data class InternalProductSearchResponse(
    val items: List<ProductDetailResponse>,
    val nextBefore: Long?,
) {
    companion object {
        fun from(result: ProductPageResult): InternalProductSearchResponse {
            return InternalProductSearchResponse(
                items = result.items.map { item -> ProductDetailResponse.from(item) },
                nextBefore = result.nextCursor,
            )
        }
    }
}
