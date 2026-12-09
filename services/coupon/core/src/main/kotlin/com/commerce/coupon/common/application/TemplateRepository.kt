package com.commerce.coupon.common.application

import com.commerce.coupon.common.domain.CouponTemplate
import com.commerce.coupon.common.domain.DiscountPolicy
import java.time.Instant

interface TemplateRepository {
    fun create(
        name: String,
        discountPolicy: DiscountPolicy,
        maxIssueCount: Int,
        validDays: Int,
        firstCome: Boolean,
        createdAt: Instant,
    ): Long

    fun find(templateId: Long): CouponTemplate

    fun findIssuedCount(templateId: Long): Int?

    fun lockIssuedCount(templateId: Long): Int?

    fun incrementIssuedCount(templateId: Long): Boolean
}
