package com.daon.commerce.display.viewing.infra.order.dto

import com.daon.commerce.display.viewing.domain.ProductCard
import com.fasterxml.jackson.annotation.JsonIgnoreProperties

@JsonIgnoreProperties(ignoreUnknown = true)
data class OrderDisplayProductResponse(
    val productId: Long,
    val name: String,
    val price: Long,
    val status: String,
    val purchasable: Boolean,
) {
    fun toCard(): ProductCard {
        return ProductCard(
            productId = productId,
            name = name,
            price = price,
            onSale = status == ON_SALE,
            purchasable = purchasable,
        )
    }

    companion object {
        private const val ON_SALE = "ON_SALE"
    }
}
