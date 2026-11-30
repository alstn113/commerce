package com.daon.commerce.catalog.search.domain

data class SearchCursor(
    val source: SearchSource,
    val queryHash: String,
    val primary: String?,
    val productId: Long,
)
