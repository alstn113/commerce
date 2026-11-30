package com.daon.commerce.display.exhibition.presentation.api.dto

import com.daon.commerce.display.exhibition.application.dto.ExhibitionOutlineResult
import com.daon.commerce.display.exhibition.domain.DisplayStatus
import java.time.Instant

data class ExhibitionOutlineResponse(
    val exhibitionId: Long,
    val title: String,
    val status: DisplayStatus,
    val startAt: Instant,
    val endAt: Instant,
    val version: Long,
    val minServeVersion: Long,
) {
    companion object {
        fun from(result: ExhibitionOutlineResult): ExhibitionOutlineResponse {
            return ExhibitionOutlineResponse(
                exhibitionId = result.exhibitionId,
                title = result.title,
                status = result.status,
                startAt = result.startAt,
                endAt = result.endAt,
                version = result.version,
                minServeVersion = result.minServeVersion,
            )
        }
    }
}
