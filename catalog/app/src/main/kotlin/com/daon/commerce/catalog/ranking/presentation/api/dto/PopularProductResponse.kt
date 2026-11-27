package com.daon.commerce.catalog.ranking.presentation.api.dto

import com.daon.commerce.catalog.ranking.domain.PopularProduct

data class PopularProductResponse(
    val rank: Int,
    val productId: Long,
    val name: String,
    val price: Long,
) {
    companion object {
        fun from(
            rank: Int,
            product: PopularProduct,
        ): PopularProductResponse {
            return PopularProductResponse(
                rank = rank,
                productId = product.productId,
                name = product.name,
                price = product.price,
            )
        }
    }
}
