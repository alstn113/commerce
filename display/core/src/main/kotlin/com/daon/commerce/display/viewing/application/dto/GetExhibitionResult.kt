package com.daon.commerce.display.viewing.application.dto

import java.time.Duration
import java.time.Instant

data class GetExhibitionResult(
    val exhibitionId: Long,
    val title: String,
    val startAt: Instant,
    val endAt: Instant,
    val version: Long,
    val asOf: Instant,
    val stale: Boolean,
    val sections: List<ExhibitionSectionResult>,
    val maxAge: Duration,
)
