package com.daon.commerce.catalog.indexing.domain

data class ProductEventRecord(
    val document: ProductDocument,
    val origin: ProductEventOrigin,
)
