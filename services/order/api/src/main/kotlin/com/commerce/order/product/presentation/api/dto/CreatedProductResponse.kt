package com.commerce.order.product.presentation.api.dto

import com.commerce.order.product.application.dto.CreatedProductResult

data class CreatedProductResponse(val productId: Long, val skuIds: List<Long>) {
    companion object {
        fun from(result: CreatedProductResult): CreatedProductResponse {
            return CreatedProductResponse(
                productId = result.productId,
                skuIds = result.skuIds,
            )
        }
    }
}
