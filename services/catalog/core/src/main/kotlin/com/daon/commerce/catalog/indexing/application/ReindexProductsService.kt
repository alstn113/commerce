package com.daon.commerce.catalog.indexing.application

import com.daon.commerce.catalog.indexing.application.dto.ReindexProductsResult
import org.springframework.stereotype.Service

@Service
class ReindexProductsService(private val reindexProductsHandler: ReindexProductsHandler) {
    operator fun invoke(): ReindexProductsResult {
        return reindexProductsHandler.reindex()
    }
}
