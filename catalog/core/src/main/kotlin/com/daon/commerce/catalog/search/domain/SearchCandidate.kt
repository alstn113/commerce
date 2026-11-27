package com.daon.commerce.catalog.search.domain

data class SearchCandidate(
    val productId: Long,
    val name: String,
    val category: String,
    val price: Long,
    val primarySortValue: String?,
)
