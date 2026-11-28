package com.daon.commerce.display.viewing.infra.redis.dto

import java.time.Instant

data class StoredExhibitionBody(
    val exhibitionId: Long,
    val title: String,
    val startAt: Instant,
    val endAt: Instant,
    val sections: List<StoredSection>,
)
