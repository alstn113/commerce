package com.daon.commerce.order.product.presentation.api.dto

import com.daon.commerce.order.product.application.dto.ProductPageResult

data class InternalProductSearchResponse(val items: List<InternalProductResponse>, val nextBefore: Long?) {
    companion object {
        fun from(result: ProductPageResult): InternalProductSearchResponse {
            return InternalProductSearchResponse(
                items = result.items.map { item -> InternalProductResponse.from(item) },
                nextBefore = result.nextCursor,
            )
        }
    }
}
