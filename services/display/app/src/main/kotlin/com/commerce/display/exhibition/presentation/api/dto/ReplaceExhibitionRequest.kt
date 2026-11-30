package com.commerce.display.exhibition.presentation.api.dto

import com.commerce.display.exhibition.application.dto.ReplaceExhibitionCommand
import com.commerce.display.exhibition.domain.ExhibitionLimits
import jakarta.validation.Valid
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Size
import java.time.Instant

data class ReplaceExhibitionRequest(
    @field:NotNull
    val expectedVersion: Long?,
    @field:NotBlank
    @field:Size(max = ExhibitionLimits.MAX_TITLE_LENGTH)
    val title: String,
    @field:NotNull
    val startAt: Instant?,
    @field:NotNull
    val endAt: Instant?,
    @field:NotNull
    @field:Valid
    val sections: List<SectionRequest>?,
) {
    fun toCommand(exhibitionId: Long): ReplaceExhibitionCommand {
        return ReplaceExhibitionCommand(
            exhibitionId = exhibitionId,
            expectedVersion = checkNotNull(expectedVersion),
            title = title,
            startAt = checkNotNull(startAt),
            endAt = checkNotNull(endAt),
            sections = checkNotNull(sections).map { section -> section.toSection() },
        )
    }
}
