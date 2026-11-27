package com.daon.commerce.catalog.indexing.application

import com.daon.commerce.catalog.indexing.application.dto.ReindexProductsResult
import com.daon.commerce.catalog.indexing.application.port.ProductIndexPort
import org.springframework.stereotype.Service

@Service
class BootstrapReindexService(
    private val productIndexPort: ProductIndexPort,
    private val reindexProductsHandler: ReindexProductsHandler,
) {
    operator fun invoke(): ReindexProductsResult? {
        if (productIndexPort.liveIndexName() != null) {
            return null
        }
        return reindexProductsHandler.reindex()
    }
}
