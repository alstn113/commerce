package com.commerce.order.ordering.presentation.api.dto

import com.commerce.order.ordering.application.dto.ProductSalesPageResult

data class ProductSalesResponse(val items: List<ProductSaleResponse>, val nextCursor: String?) {
    companion object {
        fun from(result: ProductSalesPageResult): ProductSalesResponse {
            return ProductSalesResponse(
                items = result.items.map { item -> ProductSaleResponse.from(item) },
                nextCursor = result.nextCursor,
            )
        }
    }
}
