package com.daon.commerce.catalog.indexing.application

import com.daon.commerce.catalog.indexing.application.dto.ReindexProductsResult
import org.springframework.stereotype.Service

@Service
class BootstrapReindexService(
    private val productIndex: ProductIndex,
    private val reindexProductsHandler: ReindexProductsHandler,
) {
    operator fun invoke(): ReindexProductsResult? {
        if (productIndex.liveIndexName() != null) {
            return null
        }
        return reindexProductsHandler.reindex()
    }
}
