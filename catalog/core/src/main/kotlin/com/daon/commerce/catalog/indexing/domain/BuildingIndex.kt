package com.daon.commerce.catalog.indexing.domain

import java.time.Instant

data class BuildingIndex(
    val name: String,
    val startedAt: Instant,
)
