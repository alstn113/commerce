package com.daon.commerce.catalog.ranking.application.dto

import com.daon.commerce.catalog.ranking.domain.PopularProduct
import java.time.Duration
import java.time.Instant

data class PopularProductsResult(
    val builtAt: Instant,
    val stale: Boolean,
    val servableFor: Duration,
    val windowHours: Long,
    val items: List<PopularProduct>,
)
