package com.daon.commerce.display.viewing.presentation.api.dto

import com.daon.commerce.display.viewing.application.dto.ExhibitionSectionResult
import java.time.Instant

data class ExhibitionSectionResponse(
    val title: String,
    val startAt: Instant,
    val endAt: Instant,
    val items: List<ExhibitionItemResponse>,
) {
    companion object {
        fun from(result: ExhibitionSectionResult): ExhibitionSectionResponse {
            return ExhibitionSectionResponse(
                title = result.title,
                startAt = result.startAt,
                endAt = result.endAt,
                items = result.items.map { item -> ExhibitionItemResponse.from(item) },
            )
        }
    }
}
