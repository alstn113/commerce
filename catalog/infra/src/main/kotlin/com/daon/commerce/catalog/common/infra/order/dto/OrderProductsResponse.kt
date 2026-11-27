package com.daon.commerce.catalog.common.infra.order.dto

import com.fasterxml.jackson.annotation.JsonIgnoreProperties

@JsonIgnoreProperties(ignoreUnknown = true)
data class OrderProductsResponse(val items: List<OrderProductResponse>)
