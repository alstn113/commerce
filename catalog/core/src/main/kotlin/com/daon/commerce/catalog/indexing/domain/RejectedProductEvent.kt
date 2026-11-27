package com.daon.commerce.catalog.indexing.domain

data class RejectedProductEvent(
    val origin: ProductEventOrigin,
    val reason: String,
)
