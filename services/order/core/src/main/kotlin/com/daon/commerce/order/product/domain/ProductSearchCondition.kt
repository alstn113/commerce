package com.daon.commerce.order.product.domain

data class ProductSearchCondition(
    val keyword: String,
    val strategy: ProductSearchStrategy,
    val category: String?,
    val minPrice: Long?,
    val maxPrice: Long?,
    val before: Long?,
    val limit: Int,
)
