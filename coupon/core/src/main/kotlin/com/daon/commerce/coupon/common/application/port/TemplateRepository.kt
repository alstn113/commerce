package com.daon.commerce.coupon.common.application.port

import com.daon.commerce.coupon.common.application.dto.FirstComeEvent
import com.daon.commerce.coupon.common.domain.CouponTemplate
import com.daon.commerce.coupon.common.domain.DiscountPolicy
import java.time.Instant

interface TemplateRepository {
    fun create(
        name: String,
        discountPolicy: DiscountPolicy,
        maxIssueCount: Int,
        validDays: Int,
        firstCome: Boolean,
        createdAt: Instant,
        waitingRoom: Boolean = false,
    ): Long

    fun find(templateId: Long): CouponTemplate

    fun findIssueCount(templateId: Long): Int?

    fun lockIssueCount(templateId: Long): Int?

    fun incrementIssueCount(templateId: Long): Boolean

    fun openFirstComeEvents(now: Instant): List<FirstComeEvent>
}
