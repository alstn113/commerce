package com.daon.commerce.order.ordering.application

import java.time.Duration
import java.time.Instant

data class ProductSalesPolicy(
    val maxWindow: Duration,
    val defaultPageOrders: Int,
    val maxPageOrders: Int,
    val maxTopLimit: Int,
    val pageConcurrency: Int,
    val topConcurrency: Int,
    val queryTimeout: Duration,
) {
    fun isValidWindow(
        from: Instant,
        to: Instant,
    ): Boolean {
        return from.isBefore(to) && Duration.between(from, to) <= maxWindow
    }
}
