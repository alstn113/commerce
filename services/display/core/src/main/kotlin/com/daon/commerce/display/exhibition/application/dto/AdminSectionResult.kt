package com.daon.commerce.display.exhibition.application.dto

import com.daon.commerce.display.exhibition.domain.DisplayStatus
import com.daon.commerce.display.exhibition.domain.ExhibitionSection
import com.daon.commerce.display.exhibition.domain.SectionType
import com.daon.commerce.display.exhibition.domain.SelectionType
import java.time.Instant

data class AdminSectionResult(
    val title: String,
    val type: SectionType,
    val selectionType: SelectionType,
    val sortOrder: Int,
    val status: DisplayStatus,
    val startAt: Instant,
    val endAt: Instant,
    val productIds: List<Long>,
) {
    companion object {
        fun from(section: ExhibitionSection): AdminSectionResult {
            return AdminSectionResult(
                title = section.title,
                type = section.type,
                selectionType = section.selectionType,
                sortOrder = section.sortOrder,
                status = section.status,
                startAt = section.startAt,
                endAt = section.endAt,
                productIds = section.productIds,
            )
        }
    }
}
