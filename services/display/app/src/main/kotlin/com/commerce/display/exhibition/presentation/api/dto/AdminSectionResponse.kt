package com.commerce.display.exhibition.presentation.api.dto

import com.commerce.display.exhibition.application.dto.AdminSectionResult
import com.commerce.display.exhibition.domain.DisplayStatus
import com.commerce.display.exhibition.domain.SectionType
import com.commerce.display.exhibition.domain.SelectionType
import java.time.Instant

data class AdminSectionResponse(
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
        fun from(result: AdminSectionResult): AdminSectionResponse {
            return AdminSectionResponse(
                title = result.title,
                type = result.type,
                selectionType = result.selectionType,
                sortOrder = result.sortOrder,
                status = result.status,
                startAt = result.startAt,
                endAt = result.endAt,
                productIds = result.productIds,
            )
        }
    }
}
