package com.commerce.order.product.presentation.api.dto

import com.commerce.order.product.application.dto.ProductPageResult

data class InternalProductScanResponse(val items: List<InternalProductResponse>, val nextAfterId: Long?) {
    companion object {
        fun from(result: ProductPageResult): InternalProductScanResponse {
            return InternalProductScanResponse(
                items = result.items.map { item -> InternalProductResponse.from(item) },
                nextAfterId = result.nextCursor,
            )
        }
    }
}
