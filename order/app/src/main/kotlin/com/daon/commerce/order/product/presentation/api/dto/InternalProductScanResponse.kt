package com.daon.commerce.order.product.presentation.api.dto

import com.daon.commerce.order.product.application.dto.ProductPageResult

data class InternalProductScanResponse(
    val items: List<ProductDetailResponse>,
    val nextAfterId: Long?,
) {
    companion object {
        fun from(result: ProductPageResult): InternalProductScanResponse {
            return InternalProductScanResponse(
                items = result.items.map { item -> ProductDetailResponse.from(item) },
                nextAfterId = result.nextCursor,
            )
        }
    }
}
