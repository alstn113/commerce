package com.commerce.order.product.application.dto

import com.commerce.order.product.domain.ProductSearchStrategy

data class SearchProductsQuery(
    val keyword: String,
    val strategy: ProductSearchStrategy,
    val category: String?,
    val minPrice: Long?,
    val maxPrice: Long?,
    val before: Long?,
    val size: Int,
)
