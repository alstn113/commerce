package com.commerce.order.product.application.dto

import com.commerce.order.product.domain.Product
import com.commerce.order.product.domain.ProductSnapshot
import com.commerce.order.product.domain.ProductStatus

data class ProductResult(
    val id: Long,
    val name: String,
    val category: String,
    val price: Long,
    val availableQuantity: Long,
    val status: ProductStatus,
    val version: Long,
) {
    companion object {
        fun from(product: Product, availableQuantity: Long): ProductResult {
            return ProductResult(
                id = product.id,
                name = product.name,
                category = product.category,
                price = product.price,
                availableQuantity = availableQuantity,
                status = product.status,
                version = product.version,
            )
        }

        fun from(snapshot: ProductSnapshot): ProductResult {
            return from(
                product = snapshot.product,
                availableQuantity = snapshot.availableQuantity,
            )
        }
    }
}
