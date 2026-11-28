package com.daon.commerce.display.viewing.application.dto

import java.time.Instant

data class ExhibitionSectionResult(
    val title: String,
    val startAt: Instant,
    val endAt: Instant,
    val items: List<ExhibitionItemResult>,
)
