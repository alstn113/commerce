package com.commerce.catalog.search.application.dto

data class FallbackSearchQuery(
    val keyword: String,
    val category: String?,
    val minPrice: Long?,
    val maxPrice: Long?,
    val before: Long?,
    val size: Int,
)
