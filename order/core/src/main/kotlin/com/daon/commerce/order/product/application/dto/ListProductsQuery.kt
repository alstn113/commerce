package com.daon.commerce.order.product.application.dto

data class ListProductsQuery(
    val category: String?,
    val before: Long?,
    val size: Int,
)
