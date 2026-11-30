package com.daon.commerce.display.exhibition.presentation.api.dto

import com.daon.commerce.display.exhibition.application.dto.AdminExhibitionResult
import com.daon.commerce.display.exhibition.domain.DisplayStatus
import java.time.Instant

data class AdminExhibitionResponse(
    val exhibitionId: Long,
    val title: String,
    val status: DisplayStatus,
    val startAt: Instant,
    val endAt: Instant,
    val version: Long,
    val minServeVersion: Long,
    val sections: List<AdminSectionResponse>,
) {
    companion object {
        fun from(result: AdminExhibitionResult): AdminExhibitionResponse {
            return AdminExhibitionResponse(
                exhibitionId = result.exhibitionId,
                title = result.title,
                status = result.status,
                startAt = result.startAt,
                endAt = result.endAt,
                version = result.version,
                minServeVersion = result.minServeVersion,
                sections = result.sections.map { section -> AdminSectionResponse.from(section) },
            )
        }
    }
}
