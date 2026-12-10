package com.commerce.coupon.firstcome.application

import com.commerce.coupon.firstcome.application.dto.FirstComeIssueResult
import java.time.Instant

interface FirstComeBatchStore {
    fun findResults(templateId: Long, users: List<Long>): Map<Long, FirstComeIssueResult>

    fun issue(
        templateId: Long,
        users: List<Long>,
        expiresAt: Instant,
        now: Instant,
    ): Map<Long, Long>

    fun addIssued(templateId: Long, quantity: Int)

    fun saveResults(templateId: Long, results: Map<Long, FirstComeIssueResult>, now: Instant)
}
