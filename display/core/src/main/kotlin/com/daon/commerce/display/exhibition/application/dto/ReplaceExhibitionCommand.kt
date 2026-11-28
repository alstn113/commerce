package com.daon.commerce.display.exhibition.application.dto

import com.daon.commerce.display.exhibition.domain.ExhibitionSection
import java.time.Instant

data class ReplaceExhibitionCommand(
    val exhibitionId: Long,
    val expectedVersion: Long,
    val title: String,
    val startAt: Instant,
    val endAt: Instant,
    val sections: List<ExhibitionSection>,
)
