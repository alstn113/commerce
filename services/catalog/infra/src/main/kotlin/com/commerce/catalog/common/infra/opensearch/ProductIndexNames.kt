package com.commerce.catalog.common.infra.opensearch

object ProductIndexNames {
    const val WRITE_ALIAS = "products"
    const val VISIBLE_ALIAS = "products-visible"
    const val REINDEX_TARGET_ALIAS = "products-reindex-target"
    const val INDEX_PREFIX = "products-v"
    const val INDEX_PATTERN = "products-v*"
    const val VISIBLE_STATUS = "ON_SALE"
    private val GENERATION_INDEX = Regex("products-v([0-9]+)")

    fun generationOf(indexName: String): Int? {
        return GENERATION_INDEX
            .matchEntire(indexName)
            ?.groupValues
            ?.get(1)
            ?.toIntOrNull()
    }
}
