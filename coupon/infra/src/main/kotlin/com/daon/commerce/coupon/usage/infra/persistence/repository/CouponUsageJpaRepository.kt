package com.daon.commerce.coupon.usage.infra.persistence.repository

import com.daon.commerce.coupon.usage.domain.UsageStatus
import com.daon.commerce.coupon.usage.infra.persistence.entity.CouponUsageEntity
import jakarta.persistence.LockModeType
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import java.time.Instant

interface CouponUsageJpaRepository : JpaRepository<CouponUsageEntity, String> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select couponUsage from CouponUsageEntity couponUsage where couponUsage.usageId = :usageId")
    fun findForUpdate(usageId: String): CouponUsageEntity?

    @Modifying
    @Query(
        """
        update CouponUsageEntity couponUsage
        set couponUsage.status = :status, couponUsage.updatedAt = :now
        where couponUsage.usageId = :usageId
        """,
    )
    fun updateStatus(
        usageId: String,
        status: UsageStatus,
        now: Instant,
    ): Int

    @Query(
        """
        select couponUsage from CouponUsageEntity couponUsage
        where couponUsage.usageId = :usageId or couponUsage.paymentAttemptId = :attemptId
        """,
    )
    fun findByUsageOrAttempt(
        usageId: String?,
        attemptId: String?,
    ): List<CouponUsageEntity>
}
