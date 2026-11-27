package com.daon.commerce.catalog.ranking.infra.order.dto

import com.fasterxml.jackson.annotation.JsonIgnoreProperties

@JsonIgnoreProperties(ignoreUnknown = true)
data class OrderProductResponse(
    val productId: Long,
    val name: String,
    val price: Long,
    val status: String,
)
