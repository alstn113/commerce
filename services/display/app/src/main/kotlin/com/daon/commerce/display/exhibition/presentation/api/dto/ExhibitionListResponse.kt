package com.daon.commerce.display.exhibition.presentation.api.dto

import com.daon.commerce.display.exhibition.application.dto.ExhibitionPageResult

data class ExhibitionListResponse(val items: List<ExhibitionOutlineResponse>, val nextBefore: Long?) {
    companion object {
        fun from(result: ExhibitionPageResult): ExhibitionListResponse {
            return ExhibitionListResponse(
                items = result.items.map { item -> ExhibitionOutlineResponse.from(item) },
                nextBefore = result.nextBefore,
            )
        }
    }
}
