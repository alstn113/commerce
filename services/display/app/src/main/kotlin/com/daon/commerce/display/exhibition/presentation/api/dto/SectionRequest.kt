package com.daon.commerce.display.exhibition.presentation.api.dto

import com.daon.commerce.display.exhibition.domain.DisplayStatus
import com.daon.commerce.display.exhibition.domain.ExhibitionLimits
import com.daon.commerce.display.exhibition.domain.ExhibitionSection
import com.daon.commerce.display.exhibition.domain.SectionType
import com.daon.commerce.display.exhibition.domain.SelectionType
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Size
import java.time.Instant

data class SectionRequest(
    @field:NotBlank
    @field:Size(max = ExhibitionLimits.MAX_TITLE_LENGTH)
    val title: String,
    @field:NotNull
    val type: SectionType?,
    @field:NotNull
    val selectionType: SelectionType?,
    @field:NotNull
    val sortOrder: Int?,
    @field:NotNull
    val status: DisplayStatus?,
    @field:NotNull
    val startAt: Instant?,
    @field:NotNull
    val endAt: Instant?,
    @field:NotNull
    val productIds: List<Long>?,
) {
    fun toSection(): ExhibitionSection {
        return ExhibitionSection(
            title = title,
            type = checkNotNull(type),
            selectionType = checkNotNull(selectionType),
            sortOrder = checkNotNull(sortOrder),
            status = checkNotNull(status),
            startAt = checkNotNull(startAt),
            endAt = checkNotNull(endAt),
            productIds = checkNotNull(productIds),
        )
    }
}
