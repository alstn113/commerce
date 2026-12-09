package com.commerce.coupon.firstcome.application

import com.commerce.coupon.firstcome.application.dto.PendingIssueRequest
import java.time.Duration

interface IssueRequestOutbox {
    fun pendingOlderThan(age: Duration, limit: Int): List<PendingIssueRequest>

    fun remove(request: PendingIssueRequest)
}
