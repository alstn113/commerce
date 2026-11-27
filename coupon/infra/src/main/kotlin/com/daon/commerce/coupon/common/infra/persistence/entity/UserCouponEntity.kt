package com.daon.commerce.coupon.common.infra.persistence.entity

import com.daon.commerce.coupon.common.domain.CouponSource
import com.daon.commerce.coupon.common.domain.UserCoupon
import com.daon.commerce.coupon.common.domain.UserCouponStatus
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

@Entity
@Table(name = "user_coupons")
class UserCouponEntity(
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long? = null,
    var userId: Long,
    var templateId: Long,
    @Enumerated(EnumType.STRING)
    var status: UserCouponStatus,
    var holderAttemptId: String?,
    var expiresAt: Instant,
    @Enumerated(EnumType.STRING)
    var source: CouponSource,
    var issueKey: String?,
    var sourceUsageId: String?,
    var issuedAt: Instant,
) {
    fun toDomain(): UserCoupon {
        return UserCoupon(
            id = checkNotNull(id) { "user coupon not persisted" },
            userId = userId,
            templateId = templateId,
            status = status,
            holderAttemptId = holderAttemptId,
            expiresAt = expiresAt,
            source = source,
        )
    }
}
