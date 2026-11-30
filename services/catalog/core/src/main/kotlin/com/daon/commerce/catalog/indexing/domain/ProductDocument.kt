package com.daon.commerce.catalog.indexing.domain

import java.time.Instant

data class ProductDocument(
    val productId: Long,
    val version: Long,
    val name: String,
    val category: String,
    val price: Long,
    val status: String,
    val occurredAt: Instant,
)
