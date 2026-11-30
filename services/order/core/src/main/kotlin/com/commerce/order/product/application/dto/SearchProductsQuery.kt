package com.commerce.order.product.application.dto

data class SearchProductsQuery(
    val keyword: String,
    val category: String?,
    val minPrice: Long?,
    val maxPrice: Long?,
    val before: Long?,
    val size: Int,
)
