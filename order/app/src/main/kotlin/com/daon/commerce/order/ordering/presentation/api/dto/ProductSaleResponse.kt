package com.daon.commerce.order.ordering.presentation.api.dto

import com.daon.commerce.order.ordering.application.dto.ProductSaleResult

data class ProductSaleResponse(
    val productId: Long,
    val quantity: Long,
) {
    companion object {
        fun from(result: ProductSaleResult): ProductSaleResponse {
            return ProductSaleResponse(
                productId = result.productId,
                quantity = result.quantity,
            )
        }
    }
}
