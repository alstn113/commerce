package com.daon.commerce.order.product.presentation.api.dto

import com.daon.commerce.order.product.application.dto.DisplayProductResult

data class InternalDisplayProductsResponse(val items: List<InternalDisplayProductResponse>) {
    companion object {
        fun from(results: List<DisplayProductResult>): InternalDisplayProductsResponse {
            return InternalDisplayProductsResponse(
                results.map { result ->
                    InternalDisplayProductResponse.from(result)
                },
            )
        }
    }
}
