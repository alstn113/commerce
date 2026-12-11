package com.commerce.coupon.firstcome.application

import com.commerce.coupon.firstcome.application.dto.FirstComeIssueResult
import java.time.Instant

interface FirstComeBatchStore {
    fun findResults(templateId: Long, userIds: List<Long>): Map<Long, FirstComeIssueResult>

    fun insertCoupons(
        templateId: Long,
        userIds: List<Long>,
        expiresAt: Instant,
        now: Instant,
    ): Map<Long, Long>

    fun incrementIssuedCount(templateId: Long, quantity: Int)

    fun insertResults(templateId: Long, results: Map<Long, FirstComeIssueResult>, now: Instant)
}
