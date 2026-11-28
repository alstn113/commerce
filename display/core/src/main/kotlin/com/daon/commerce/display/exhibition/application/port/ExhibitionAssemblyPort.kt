package com.daon.commerce.display.exhibition.application.port

import com.daon.commerce.display.exhibition.application.dto.ExhibitionCheckResult
import com.daon.commerce.display.exhibition.domain.Exhibition

interface ExhibitionAssemblyPort {
    fun check(exhibition: Exhibition): ExhibitionCheckResult

    fun refresh(exhibitionId: Long, version: Long)
}
