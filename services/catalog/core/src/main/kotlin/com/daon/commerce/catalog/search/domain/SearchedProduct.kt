package com.daon.commerce.catalog.search.domain

data class SearchedProduct(
    val productId: Long,
    val name: String,
    val category: String,
    val price: Long,
    val soldOut: Boolean?,
    val verified: Boolean,
)
