package com.daon.commerce.order.ordering.application.dto

import java.time.Instant

data class ProductSalesQuery(
    val from: Instant,
    val to: Instant,
    val cursor: String?,
    val pageOrders: Int?,
)
