package com.commerce.display.exhibition.application.dto

import com.commerce.display.exhibition.domain.DisplayStatus
import com.commerce.display.exhibition.domain.ExhibitionOutline
import java.time.Instant

data class ExhibitionOutlineResult(
    val exhibitionId: Long,
    val title: String,
    val status: DisplayStatus,
    val startAt: Instant,
    val endAt: Instant,
    val version: Long,
    val minServeVersion: Long,
) {
    companion object {
        fun from(outline: ExhibitionOutline): ExhibitionOutlineResult {
            return ExhibitionOutlineResult(
                exhibitionId = outline.id,
                title = outline.title,
                status = outline.status,
                startAt = outline.startAt,
                endAt = outline.endAt,
                version = outline.version,
                minServeVersion = outline.minServeVersion,
            )
        }
    }
}
