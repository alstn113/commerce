package com.daon.commerce.coupon.usage.infra.persistence

import com.daon.commerce.coupon.usage.application.port.UsageRepository
import com.daon.commerce.coupon.usage.domain.CouponUsage
import com.daon.commerce.coupon.usage.domain.UsageStatus
import com.daon.commerce.coupon.usage.infra.persistence.entity.CouponUsageEntity
import com.daon.commerce.coupon.usage.infra.persistence.repository.CouponUsageJpaRepository
import jakarta.persistence.EntityManager
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

@Repository
@Transactional
class UsagePersistenceAdapter(
    private val couponUsageJpaRepository: CouponUsageJpaRepository,
    private val entityManager: EntityManager,
) : UsageRepository {
    override fun lock(usageId: String): CouponUsage? {
        return couponUsageJpaRepository.findForUpdate(usageId)?.toDomain()
    }

    override fun insert(
        usageId: String,
        orderId: Long?,
        attemptId: String,
        userCouponId: Long,
        status: UsageStatus,
        discount: Long?,
        now: Instant,
    ) {
        entityManager.persist(
            CouponUsageEntity(
                usageId = usageId,
                orderId = orderId,
                paymentAttemptId = attemptId,
                userCouponId = userCouponId,
                status = status,
                discountAmount = discount,
                updatedAt = now,
            ),
        )
        entityManager.flush()
    }

    override fun setStatus(
        usageId: String,
        status: UsageStatus,
        now: Instant,
    ) {
        couponUsageJpaRepository.updateStatus(usageId = usageId, status = status, now = now)
    }

    override fun findByUsageOrAttempt(
        usageId: String?,
        attemptId: String?,
    ): List<CouponUsage> {
        return couponUsageJpaRepository
            .findByUsageOrAttempt(usageId = usageId, attemptId = attemptId)
            .map { usage -> usage.toDomain() }
    }
}
