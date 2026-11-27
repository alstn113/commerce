package com.daon.commerce.coupon.usage.infra.persistence.repository

import com.daon.commerce.coupon.usage.infra.persistence.entity.CouponUsageCommandEntity
import com.daon.commerce.coupon.usage.infra.persistence.entity.CouponUsageCommandId
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query

interface CouponUsageCommandJpaRepository : JpaRepository<CouponUsageCommandEntity, CouponUsageCommandId> {
    fun findAllByUsageIdOrderBySequence(usageId: String): List<CouponUsageCommandEntity>

    @Modifying
    @Query("delete from CouponUsageCommandEntity command where command.usageId in :usageIds")
    fun deleteAllByUsageIds(usageIds: List<String>): Int
}
