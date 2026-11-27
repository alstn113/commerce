package com.daon.commerce.catalog.indexing.application.port

import com.daon.commerce.catalog.indexing.domain.BuildingIndex
import com.daon.commerce.catalog.indexing.domain.ProductDocument
import com.daon.commerce.catalog.indexing.domain.ProductIndexOutcome

interface ProductIndexPort {
    fun ensureLiveIndex()

    fun index(documents: List<ProductDocument>): ProductIndexOutcome

    fun indexInto(
        indexName: String,
        documents: List<ProductDocument>,
    ): ProductIndexOutcome

    fun liveIndexName(): String?

    fun buildingIndexes(): List<BuildingIndex>

    fun createBuildingIndex(): String

    fun refresh(indexName: String)

    fun documentCount(indexName: String): Long

    fun swapLiveIndex(indexName: String): String?

    fun deleteIndex(indexName: String)

    fun deleteOutdatedIndexes(retain: Int)
}
