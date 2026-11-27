package com.daon.commerce.order.product.application.dto

import com.daon.commerce.order.product.domain.Product
import com.daon.commerce.order.product.domain.ProductStatus

data class ProductResult(
    val id: Long,
    val name: String,
    val category: String,
    val price: Long,
    val stock: Int,
    val status: ProductStatus,
    val version: Long,
) {
    companion object {
        fun from(product: Product): ProductResult {
            return ProductResult(
                id = product.id,
                name = product.name,
                category = product.category,
                price = product.price,
                stock = product.stock,
                status = product.status,
                version = product.version,
            )
        }
    }
}
