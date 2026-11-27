package com.daon.commerce.catalog.ranking.infra.order.dto

import com.fasterxml.jackson.annotation.JsonIgnoreProperties

@JsonIgnoreProperties(ignoreUnknown = true)
data class OrderProductSalesResponse(
    val items: List<OrderProductSaleResponse>,
    val nextCursor: String?,
)
