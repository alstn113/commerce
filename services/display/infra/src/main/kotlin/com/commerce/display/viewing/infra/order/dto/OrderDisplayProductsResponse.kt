package com.commerce.display.viewing.infra.order.dto

import com.fasterxml.jackson.annotation.JsonIgnoreProperties

@JsonIgnoreProperties(ignoreUnknown = true)
data class OrderDisplayProductsResponse(val items: List<OrderDisplayProductResponse>)
