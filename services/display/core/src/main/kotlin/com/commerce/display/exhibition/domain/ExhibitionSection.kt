package com.commerce.display.exhibition.domain

import java.time.Instant

data class ExhibitionSection(
    val title: String,
    val type: SectionType,
    val selectionType: SelectionType,
    val sortOrder: Int,
    val status: DisplayStatus,
    val startAt: Instant,
    val endAt: Instant,
    val productIds: List<Long>,
)
