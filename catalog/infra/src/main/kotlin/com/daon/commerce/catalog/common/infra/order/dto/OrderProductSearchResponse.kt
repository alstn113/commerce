package com.daon.commerce.catalog.common.infra.order.dto

import com.fasterxml.jackson.annotation.JsonIgnoreProperties

@JsonIgnoreProperties(ignoreUnknown = true)
data class OrderProductSearchResponse(
    val items: List<OrderProductResponse>,
    val nextBefore: Long?,
)
