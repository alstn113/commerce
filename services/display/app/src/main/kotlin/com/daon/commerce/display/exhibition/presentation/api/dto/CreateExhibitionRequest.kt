package com.daon.commerce.display.exhibition.presentation.api.dto

import com.daon.commerce.display.exhibition.application.dto.CreateExhibitionCommand
import com.daon.commerce.display.exhibition.domain.ExhibitionLimits
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Size
import java.time.Instant

data class CreateExhibitionRequest(
    @field:NotBlank
    @field:Size(max = ExhibitionLimits.MAX_TITLE_LENGTH)
    val title: String,
    @field:NotNull
    val startAt: Instant?,
    @field:NotNull
    val endAt: Instant?,
) {
    fun toCommand(): CreateExhibitionCommand {
        return CreateExhibitionCommand(
            title = title,
            startAt = checkNotNull(startAt),
            endAt = checkNotNull(endAt),
        )
    }
}
