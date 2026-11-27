package com.daon.commerce.coupon.common.infra.persistence.repository

import com.daon.commerce.coupon.common.infra.persistence.entity.CouponTemplateEntity
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.NativeQuery
import java.time.Instant

interface CouponTemplateJpaRepository : JpaRepository<CouponTemplateEntity, Long> {
    @NativeQuery(
        """
        SELECT * FROM coupon_templates
        WHERE first_come
          AND created_at IS NOT NULL
          AND DATE_ADD(created_at, INTERVAL valid_days + 1 DAY) > :now
        """,
    )
    fun findOpenFirstComeEvents(now: Instant): List<CouponTemplateEntity>
}
