package com.daon.commerce.display.exhibition.presentation.api.dto

import com.daon.commerce.display.exhibition.application.dto.PublishExhibitionCommand
import jakarta.validation.constraints.NotNull

data class PublishExhibitionRequest(
    @field:NotNull
    val expectedVersion: Long?,
) {
    fun toCommand(exhibitionId: Long): PublishExhibitionCommand {
        return PublishExhibitionCommand(
            exhibitionId = exhibitionId,
            expectedVersion = checkNotNull(expectedVersion),
        )
    }
}
