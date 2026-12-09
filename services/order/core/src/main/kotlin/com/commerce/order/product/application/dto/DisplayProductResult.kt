package com.commerce.order.product.application.dto

import com.commerce.order.product.domain.ProductStatus

data class DisplayProductResult(
    val productId: Long,
    val name: String,
    val price: Long,
    val status: ProductStatus,
    val purchasable: Boolean,
    val version: Long,
) {
    companion object {
        fun from(result: ProductResult): DisplayProductResult {
            return DisplayProductResult(
                productId = result.id,
                name = result.name,
                price = result.price,
                status = result.status,
                purchasable = result.status == ProductStatus.ON_SALE && result.availableQuantity > 0,
                version = result.version,
            )
        }
    }
}
