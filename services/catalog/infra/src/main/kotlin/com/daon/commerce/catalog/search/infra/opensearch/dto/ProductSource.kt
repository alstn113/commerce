package com.daon.commerce.catalog.search.infra.opensearch.dto

import com.fasterxml.jackson.annotation.JsonIgnoreProperties

@JsonIgnoreProperties(ignoreUnknown = true)
data class ProductSource(
    val productId: Long,
    val name: String,
    val category: String,
    val price: Long,
)
