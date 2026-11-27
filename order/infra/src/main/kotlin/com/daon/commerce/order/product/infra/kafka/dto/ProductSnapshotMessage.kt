package com.daon.commerce.order.product.infra.kafka.dto

import com.daon.commerce.order.product.domain.Product
import com.daon.commerce.order.product.domain.ProductStatus

data class ProductSnapshotMessage(
    val name: String,
    val category: String,
    val price: Long,
    val status: ProductStatus,
) {
    companion object {
        fun from(product: Product): ProductSnapshotMessage {
            return ProductSnapshotMessage(
                name = product.name,
                category = product.category,
                price = product.price,
                status = product.status,
            )
        }
    }
}
