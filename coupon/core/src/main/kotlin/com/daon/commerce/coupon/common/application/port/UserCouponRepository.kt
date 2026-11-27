package com.daon.commerce.coupon.common.application.port

import com.daon.commerce.coupon.common.application.dto.ReservableCoupon
import com.daon.commerce.coupon.common.domain.CouponSource
import com.daon.commerce.coupon.common.domain.UserCoupon
import com.daon.commerce.coupon.common.domain.UserCouponStatus
import java.time.Instant

interface UserCouponRepository {
    fun findIdByIssueKey(issueKey: String): Long?

    fun insert(
        userId: Long,
        templateId: Long,
        expiresAt: Instant,
        source: CouponSource,
        issueKey: String?,
        sourceUsageId: String?,
        now: Instant,
    ): Long

    fun find(userCouponId: Long): UserCoupon

    fun lock(userCouponId: Long): UserCoupon

    fun findReservable(userCouponId: Long): ReservableCoupon?

    fun reserve(
        userCouponId: Long,
        userId: Long,
        attemptId: String,
        now: Instant,
    ): Boolean

    fun move(
        userCouponId: Long,
        attemptId: String,
        from: UserCouponStatus,
        to: UserCouponStatus,
    ): Boolean

    fun listByUser(userId: Long): List<UserCoupon>
}
