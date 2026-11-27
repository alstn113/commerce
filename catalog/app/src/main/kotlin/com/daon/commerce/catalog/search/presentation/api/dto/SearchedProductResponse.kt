package com.daon.commerce.catalog.search.presentation.api.dto

import com.daon.commerce.catalog.search.domain.SearchedProduct

data class SearchedProductResponse(
    val productId: Long,
    val name: String,
    val category: String,
    val price: Long,
    val soldOut: Boolean?,
    val verified: Boolean,
    val priceVerified: Boolean,
) {
    companion object {
        fun from(product: SearchedProduct): SearchedProductResponse {
            return SearchedProductResponse(
                productId = product.productId,
                name = product.name,
                category = product.category,
                price = product.price,
                soldOut = product.soldOut,
                verified = product.verified,
                priceVerified = product.verified,
            )
        }
    }
}
