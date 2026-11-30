package com.commerce.catalog.indexing.application.dto

data class ReindexProductsResult(val indexName: String, val scanned: Int, val previousIndexName: String?)
