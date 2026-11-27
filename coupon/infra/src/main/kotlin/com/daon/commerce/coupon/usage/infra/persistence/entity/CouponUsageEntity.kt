package com.daon.commerce.coupon.usage.infra.persistence.entity

import com.daon.commerce.coupon.usage.domain.CouponUsage
import com.daon.commerce.coupon.usage.domain.UsageStatus
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

@Entity
@Table(name = "coupon_usages")
class CouponUsageEntity(
    @Id
    var usageId: String,
    var orderId: Long?,
    var paymentAttemptId: String,
    var userCouponId: Long,
    @Enumerated(EnumType.STRING)
    var status: UsageStatus,
    var discountAmount: Long?,
    var updatedAt: Instant,
) {
    fun toDomain(): CouponUsage {
        return CouponUsage(
            usageId = usageId,
            attemptId = paymentAttemptId,
            userCouponId = userCouponId,
            status = status,
            discount = discountAmount,
        )
    }
}
