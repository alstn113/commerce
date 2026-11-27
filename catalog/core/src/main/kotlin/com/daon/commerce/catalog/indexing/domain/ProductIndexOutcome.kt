package com.daon.commerce.catalog.indexing.domain

data class ProductIndexOutcome(
    val indexed: Int,
    val stale: Int,
    val rejectedProductIds: List<Long>,
) {
    operator fun plus(other: ProductIndexOutcome): ProductIndexOutcome {
        return ProductIndexOutcome(
            indexed = indexed + other.indexed,
            stale = stale + other.stale,
            rejectedProductIds = rejectedProductIds + other.rejectedProductIds,
        )
    }

    companion object {
        val EMPTY = ProductIndexOutcome(indexed = 0, stale = 0, rejectedProductIds = emptyList())
    }
}
