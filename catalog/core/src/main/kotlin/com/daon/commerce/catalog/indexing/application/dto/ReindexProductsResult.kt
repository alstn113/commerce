package com.daon.commerce.catalog.indexing.application.dto

data class ReindexProductsResult(
    val indexName: String,
    val scanned: Int,
    val rejected: Int,
    val previousIndexName: String?,
)
