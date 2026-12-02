package com.commerce.order.product.application.dto

import com.commerce.order.product.domain.ProductStatus

data class AdminProductPageResult(val items: List<Item>, val nextBefore: Long?) {
    data class Item(
        val productId: Long,
        val name: String,
        val category: String,
        val price: Long,
        val status: ProductStatus,
    )
}
