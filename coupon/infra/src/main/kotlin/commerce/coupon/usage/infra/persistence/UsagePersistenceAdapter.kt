package commerce.coupon.usage.infra.persistence

import commerce.coupon.usage.application.port.UsageRepository
import commerce.coupon.usage.domain.CouponUsage
import commerce.coupon.usage.domain.UsageStatus
import commerce.coupon.usage.infra.persistence.entity.CouponUsageEntity
import commerce.coupon.usage.infra.persistence.repository.CouponUsageJpaRepository
import jakarta.persistence.EntityManager
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

@Repository
@Transactional
class UsagePersistenceAdapter(
    private val usages: CouponUsageJpaRepository,
    private val entityManager: EntityManager,
) : UsageRepository {
    override fun lock(usageId: String): CouponUsage? = usages.findForUpdate(usageId)?.toDomain()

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
                status = status.name,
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
        usages.updateStatus(usageId, status.name, now)
    }

    override fun findByUsageOrAttempt(
        usageId: String?,
        attemptId: String?,
    ): List<CouponUsage> = usages.findByUsageOrAttempt(usageId, attemptId).map { it.toDomain() }
}
