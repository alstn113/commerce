package com.daon.commerce.catalog.common.infra.order.dto

import com.fasterxml.jackson.annotation.JsonIgnoreProperties

@JsonIgnoreProperties(ignoreUnknown = true)
data class OrderProductResponse(
    val productId: Long,
    val name: String,
    val category: String,
    val price: Long,
    val stock: Int,
    val status: String,
    val version: Long,
)
