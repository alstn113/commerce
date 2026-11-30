package com.daon.commerce.catalog.search.application.dto

import com.daon.commerce.catalog.search.domain.SearchSort

data class SearchProductsQuery(
    val keyword: String?,
    val category: String?,
    val minPrice: Long?,
    val maxPrice: Long?,
    val sort: SearchSort,
    val size: Int,
    val cursor: String?,
)
