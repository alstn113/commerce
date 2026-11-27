package com.daon.commerce.catalog.ranking.domain

data class ProductSalesPage(
    val items: List<SoldItem>,
    val nextCursor: String?,
)
