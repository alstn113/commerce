package com.commerce.display.exhibition.presentation.api.dto

import com.commerce.display.exhibition.application.dto.ExhibitionVersionResult

data class ExhibitionVersionResponse(val version: Long) {
    companion object {
        fun from(result: ExhibitionVersionResult): ExhibitionVersionResponse {
            return ExhibitionVersionResponse(version = result.version)
        }
    }
}
