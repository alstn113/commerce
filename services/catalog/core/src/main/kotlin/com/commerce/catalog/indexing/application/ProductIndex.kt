package com.commerce.catalog.indexing.application

import com.commerce.catalog.indexing.domain.BuildingIndex
import com.commerce.catalog.indexing.domain.ProductDocument
import com.commerce.catalog.indexing.domain.ProductIndexOutcome

interface ProductIndex {
    fun index(documents: List<ProductDocument>): ProductIndexOutcome

    fun indexInto(indexName: String, documents: List<ProductDocument>): ProductIndexOutcome

    fun liveIndexName(): String?

    fun buildingIndexes(): List<BuildingIndex>

    fun createBuildingIndex(): String

    fun refresh(indexName: String)

    fun documentCount(indexName: String): Long

    fun swapLiveIndex(indexName: String): String?

    fun deleteIndex(indexName: String)

    fun deleteOutdatedIndexes(retain: Int)
}
