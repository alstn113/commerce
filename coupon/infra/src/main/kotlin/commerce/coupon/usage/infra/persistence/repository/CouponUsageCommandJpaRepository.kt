package commerce.coupon.usage.infra.persistence.repository

import commerce.coupon.usage.infra.persistence.entity.CouponUsageCommandEntity
import commerce.coupon.usage.infra.persistence.entity.CouponUsageCommandId
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query

interface CouponUsageCommandJpaRepository : JpaRepository<CouponUsageCommandEntity, CouponUsageCommandId> {
    fun findAllByUsageIdOrderBySequence(usageId: String): List<CouponUsageCommandEntity>

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from CouponUsageCommandEntity command where command.usageId in :usageIds")
    fun deleteAllByUsageIds(usageIds: List<String>): Int
}
