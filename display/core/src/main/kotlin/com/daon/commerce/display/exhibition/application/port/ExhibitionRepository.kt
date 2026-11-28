package com.daon.commerce.display.exhibition.application.port

import com.daon.commerce.display.exhibition.domain.Exhibition
import java.time.Instant

interface ExhibitionRepository {
    fun insert(title: String, startAt: Instant, endAt: Instant): Exhibition

    fun find(exhibitionId: Long): Exhibition?
}
