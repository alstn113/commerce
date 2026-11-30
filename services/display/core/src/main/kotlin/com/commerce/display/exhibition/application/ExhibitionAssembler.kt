package com.commerce.display.exhibition.application

import com.commerce.display.exhibition.application.dto.ExhibitionCheckResult
import com.commerce.display.exhibition.domain.Exhibition

interface ExhibitionAssembler {
    fun check(exhibition: Exhibition): ExhibitionCheckResult

    fun refresh(exhibitionId: Long, version: Long)
}
