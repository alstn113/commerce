package com.daon.commerce.order.product.presentation.api.dto

import com.daon.commerce.order.product.application.dto.ProductResult

data class InternalProductsResponse(val items: List<InternalProductResponse>) {
    companion object {
        fun from(results: List<ProductResult>): InternalProductsResponse {
            return InternalProductsResponse(results.map { result -> InternalProductResponse.from(result) })
        }
    }
}
