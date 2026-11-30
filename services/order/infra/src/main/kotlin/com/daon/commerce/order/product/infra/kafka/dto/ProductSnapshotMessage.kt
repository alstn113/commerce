package com.daon.commerce.order.product.infra.kafka.dto

import com.daon.commerce.order.product.domain.ProductSnapshot
import com.daon.commerce.order.product.domain.ProductStatus

data class ProductSnapshotMessage(
    val name: String,
    val category: String,
    val price: Long,
    val status: ProductStatus,
    val optionNames: List<String>,
    val skus: List<SkuMessage>,
) {
    companion object {
        fun from(snapshot: ProductSnapshot): ProductSnapshotMessage {
            return ProductSnapshotMessage(
                name = snapshot.product.name,
                category = snapshot.product.category,
                price = snapshot.product.price,
                status = snapshot.product.status,
                optionNames = snapshot.product.optionNames,
                skus = snapshot.aliveSkus.map { sku -> SkuMessage.from(sku) },
            )
        }
    }
}
