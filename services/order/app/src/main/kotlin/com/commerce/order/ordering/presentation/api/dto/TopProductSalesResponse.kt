package com.commerce.order.ordering.presentation.api.dto

import com.commerce.order.ordering.application.dto.ProductSaleResult

data class TopProductSalesResponse(val items: List<ProductSaleResponse>) {
    companion object {
        fun from(results: List<ProductSaleResult>): TopProductSalesResponse {
            return TopProductSalesResponse(results.map { result -> ProductSaleResponse.from(result) })
        }
    }
}
