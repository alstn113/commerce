package com.daon.commerce.display.exhibition.application.port

import com.daon.commerce.display.exhibition.domain.Exhibition
import com.daon.commerce.display.exhibition.domain.ExhibitionOutline
import java.time.Instant

interface ExhibitionRepository {
    fun insert(title: String, startAt: Instant, endAt: Instant): Exhibition

    fun find(exhibitionId: Long): Exhibition?

    fun findOutlines(before: Long?, size: Int): List<ExhibitionOutline>

    fun findPublishedStartingBetween(from: Instant, to: Instant): List<ExhibitionOutline>

    fun bumpVersion(exhibitionId: Long, expectedVersion: Long): Boolean

    fun overwrite(replacement: Exhibition, minServeVersion: Long)

    fun publish(exhibitionId: Long, expectedVersion: Long): Long?

    fun suspend(exhibitionId: Long): Long?

    fun deleteDraft(exhibitionId: Long, expectedVersion: Long): Boolean
}
