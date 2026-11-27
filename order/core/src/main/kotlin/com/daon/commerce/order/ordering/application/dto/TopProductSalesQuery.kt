package com.daon.commerce.order.ordering.application.dto

import java.time.Instant

data class TopProductSalesQuery(
    val from: Instant,
    val to: Instant,
    val limit: Int,
)
