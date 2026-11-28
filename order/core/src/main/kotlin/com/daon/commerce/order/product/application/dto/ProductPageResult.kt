package com.daon.commerce.order.product.application.dto

data class ProductPageResult(val items: List<ProductResult>, val nextCursor: Long?) {
    companion object {
        fun from(found: List<ProductResult>, size: Int): ProductPageResult {
            val items = found.take(size)
            return ProductPageResult(
                items = items,
                nextCursor = if (found.size > size) items.last().id else null,
            )
        }
    }
}
