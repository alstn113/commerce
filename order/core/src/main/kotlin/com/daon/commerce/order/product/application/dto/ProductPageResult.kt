package com.daon.commerce.order.product.application.dto

import com.daon.commerce.order.product.domain.Product

data class ProductPageResult(
    val items: List<ProductResult>,
    val nextCursor: Long?,
) {
    companion object {
        fun from(
            found: List<Product>,
            size: Int,
        ): ProductPageResult {
            val items = found.take(size).map { product -> ProductResult.from(product) }
            return ProductPageResult(
                items = items,
                nextCursor = if (found.size > size) items.last().id else null,
            )
        }
    }
}
