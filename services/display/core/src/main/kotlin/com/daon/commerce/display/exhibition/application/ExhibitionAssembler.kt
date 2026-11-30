package com.daon.commerce.display.exhibition.application

import com.daon.commerce.display.exhibition.application.dto.ExhibitionCheckResult
import com.daon.commerce.display.exhibition.domain.Exhibition

interface ExhibitionAssembler {
    fun check(exhibition: Exhibition): ExhibitionCheckResult

    fun refresh(exhibitionId: Long, version: Long)
}
