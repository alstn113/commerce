package com.commerce.order.product.presentation.api.dto

import com.commerce.order.product.application.dto.AdminProductPageResult
import com.commerce.order.product.domain.ProductStatus

data class AdminProductPageResponse(val items: List<Item>, val nextBefore: Long?) {
    data class Item(
        val productId: Long,
        val name: String,
        val category: String,
        val price: Long,
        val status: ProductStatus,
    )

    companion object {
        fun from(result: AdminProductPageResult): AdminProductPageResponse {
            return AdminProductPageResponse(
                items = result.items.map { item ->
                    Item(
                        productId = item.productId,
                        name = item.name,
                        category = item.category,
                        price = item.price,
                        status = item.status,
                    )
                },
                nextBefore = result.nextBefore,
            )
        }
    }
}
