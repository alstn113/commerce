package com.daon.commerce.catalog.indexing.domain

data class ProductScanPage(
    val documents: List<ProductDocument>,
    val nextAfterId: Long?,
)
