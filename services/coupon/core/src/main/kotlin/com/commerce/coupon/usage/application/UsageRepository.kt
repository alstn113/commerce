package com.commerce.coupon.usage.application

import com.commerce.coupon.usage.domain.CouponUsage
import com.commerce.coupon.usage.domain.UsageStatus
import java.time.Instant

interface UsageRepository {
    fun lock(usageId: String): CouponUsage?

    fun insert(
        usageId: String,
        orderId: Long?,
        attemptId: String,
        userCouponId: Long,
        status: UsageStatus,
        discount: Long?,
        now: Instant,
    )

    fun setStatus(usageId: String, status: UsageStatus, now: Instant)

    fun findByUsageOrAttempt(usageId: String?, attemptId: String?): List<CouponUsage>
}
