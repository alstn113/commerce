package com.daon.commerce.coupon.common.infra.persistence.repository

import com.daon.commerce.coupon.common.infra.persistence.entity.CouponTemplateStatsEntity
import jakarta.persistence.LockModeType
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Query

interface CouponTemplateStatsJpaRepository : JpaRepository<CouponTemplateStatsEntity, Long> {
    @Query("select stats.issueCount from CouponTemplateStatsEntity stats where stats.templateId = :templateId")
    fun findIssueCount(templateId: Long): Int?

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select stats from CouponTemplateStatsEntity stats where stats.templateId = :templateId")
    fun findForUpdate(templateId: Long): CouponTemplateStatsEntity?
}
