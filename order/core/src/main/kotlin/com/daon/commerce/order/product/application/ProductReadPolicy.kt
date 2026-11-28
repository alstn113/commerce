package com.daon.commerce.order.product.application

import java.time.Duration

data class ProductReadPolicy(
    val lookupConcurrency: Int,
    val scanConcurrency: Int,
    val searchConcurrency: Int,
    val displayConcurrency: Int,
    val queryTimeout: Duration,
    val lookupQueryTimeout: Duration,
)
