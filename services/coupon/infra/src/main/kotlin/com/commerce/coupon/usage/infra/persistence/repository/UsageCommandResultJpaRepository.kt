package com.commerce.coupon.usage.infra.persistence.repository

import com.commerce.coupon.usage.infra.persistence.entity.CouponUsageCommandId
import com.commerce.coupon.usage.infra.persistence.entity.UsageCommandResultEntity
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query

interface UsageCommandResultJpaRepository : JpaRepository<UsageCommandResultEntity, CouponUsageCommandId> {
    fun findAllByUsageIdOrderBySequence(usageId: String): List<UsageCommandResultEntity>

    @Modifying
    @Query("delete from UsageCommandResultEntity command where command.usageId in :usageIds")
    fun deleteAllByUsageIds(usageIds: List<String>): Int
}
