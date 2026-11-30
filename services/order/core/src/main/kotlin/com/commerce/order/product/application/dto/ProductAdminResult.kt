package com.commerce.order.product.application.dto

import com.commerce.order.product.domain.ProductSnapshot

data class ProductAdminResult(val product: ProductResult, val optionNames: List<String>, val skus: List<SkuResult>) {
    companion object {
        fun from(snapshot: ProductSnapshot): ProductAdminResult {
            return ProductAdminResult(
                product = ProductResult.from(snapshot),
                optionNames = snapshot.product.optionNames,
                skus = snapshot.skus.map { sku -> SkuResult.from(sku) },
            )
        }
    }
}
