package com.daon.commerce.catalog.indexing.infra.opensearch.dto

import com.daon.commerce.catalog.indexing.domain.ProductDocument
import java.time.Instant

data class ProductIndexDocument(
    val productId: Long,
    val name: String,
    val category: String,
    val price: Long,
    val status: String,
    val version: Long,
    val occurredAt: Long,
    val indexedAt: Long,
) {
    companion object {
        fun of(
            document: ProductDocument,
            indexedAt: Instant,
        ): ProductIndexDocument {
            return ProductIndexDocument(
                productId = document.productId,
                name = document.name,
                category = document.category,
                price = document.price,
                status = document.status,
                version = document.version,
                occurredAt = document.occurredAt.toEpochMilli(),
                indexedAt = indexedAt.toEpochMilli(),
            )
        }
    }
}
