package com.daon.commerce.display.viewing.infra.redis.dto

import java.time.Instant

data class StoredSection(
    val title: String,
    val startAt: Instant,
    val endAt: Instant,
    val items: List<StoredItem>,
)
