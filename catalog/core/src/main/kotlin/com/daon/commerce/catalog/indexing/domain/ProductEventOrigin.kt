package com.daon.commerce.catalog.indexing.domain

data class ProductEventOrigin(
    val topic: String,
    val partition: Int,
    val offset: Long,
    val key: String?,
    val value: String?,
    val signature: String?,
)
