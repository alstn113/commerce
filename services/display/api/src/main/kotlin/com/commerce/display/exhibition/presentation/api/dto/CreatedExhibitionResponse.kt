package com.commerce.display.exhibition.presentation.api.dto

import com.commerce.display.exhibition.application.dto.CreatedExhibitionResult

data class CreatedExhibitionResponse(val exhibitionId: Long, val version: Long) {
    companion object {
        fun from(result: CreatedExhibitionResult): CreatedExhibitionResponse {
            return CreatedExhibitionResponse(exhibitionId = result.exhibitionId, version = result.version)
        }
    }
}
