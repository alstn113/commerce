package com.commerce.display.exhibition.application.dto

import com.commerce.display.exhibition.domain.DisplayStatus
import com.commerce.display.exhibition.domain.Exhibition
import java.time.Instant

data class AdminExhibitionResult(
    val exhibitionId: Long,
    val title: String,
    val status: DisplayStatus,
    val startAt: Instant,
    val endAt: Instant,
    val version: Long,
    val minServeVersion: Long,
    val sections: List<AdminSectionResult>,
) {
    companion object {
        fun from(exhibition: Exhibition): AdminExhibitionResult {
            return AdminExhibitionResult(
                exhibitionId = exhibition.id,
                title = exhibition.title,
                status = exhibition.status,
                startAt = exhibition.startAt,
                endAt = exhibition.endAt,
                version = exhibition.version,
                minServeVersion = exhibition.minServeVersion,
                sections = exhibition.sections.map { section -> AdminSectionResult.from(section) },
            )
        }
    }
}
