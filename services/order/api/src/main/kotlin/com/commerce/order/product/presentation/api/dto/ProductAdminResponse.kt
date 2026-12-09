package com.commerce.order.product.presentation.api.dto

import com.commerce.order.product.application.dto.ProductAdminResult
import com.commerce.order.product.domain.ProductStatus

data class ProductAdminResponse(
    val productId: Long,
    val name: String,
    val category: String,
    val price: Long,
    val stock: Long,
    val status: ProductStatus,
    val version: Long,
    val optionNames: List<String>,
    val skus: List<SkuResponse>,
) {
    companion object {
        fun from(result: ProductAdminResult): ProductAdminResponse {
            return ProductAdminResponse(
                productId = result.product.id,
                name = result.product.name,
                category = result.product.category,
                price = result.product.price,
                stock = result.product.availableQuantity,
                status = result.product.status,
                version = result.product.version,
                optionNames = result.optionNames,
                skus = result.skus.map { sku -> SkuResponse.from(sku) },
            )
        }
    }
}
