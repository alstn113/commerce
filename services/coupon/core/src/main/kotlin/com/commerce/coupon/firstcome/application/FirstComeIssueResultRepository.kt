package com.commerce.coupon.firstcome.application

import com.commerce.coupon.firstcome.application.dto.FirstComeIssueResult
import com.commerce.coupon.firstcome.domain.FirstComeIssueResultStatus
import java.time.Instant

interface FirstComeIssueResultRepository {
    fun decide(
        templateId: Long,
        userId: Long,
        status: FirstComeIssueResultStatus,
        userCouponId: Long?,
        decidedAt: Instant,
    )

    fun find(templateId: Long, userId: Long): FirstComeIssueResult?
}
