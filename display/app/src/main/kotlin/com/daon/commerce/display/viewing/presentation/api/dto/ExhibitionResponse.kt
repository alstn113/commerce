package com.daon.commerce.display.viewing.presentation.api.dto

import com.daon.commerce.display.viewing.application.dto.GetExhibitionResult
import java.time.Instant

data class ExhibitionResponse(
    val exhibitionId: Long,
    val title: String,
    val startAt: Instant,
    val endAt: Instant,
    val version: Long,
    val asOf: Instant,
    val stale: Boolean,
    val sections: List<ExhibitionSectionResponse>,
) {
    companion object {
        fun from(result: GetExhibitionResult): ExhibitionResponse {
            return ExhibitionResponse(
                exhibitionId = result.exhibitionId,
                title = result.title,
                startAt = result.startAt,
                endAt = result.endAt,
                version = result.version,
                asOf = result.asOf,
                stale = result.stale,
                sections = result.sections.map { section -> ExhibitionSectionResponse.from(section) },
            )
        }
    }
}
