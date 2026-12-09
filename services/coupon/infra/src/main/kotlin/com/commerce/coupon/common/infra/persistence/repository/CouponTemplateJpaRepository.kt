package com.commerce.coupon.common.infra.persistence.repository

import com.commerce.coupon.common.infra.persistence.entity.CouponTemplateEntity
import org.springframework.data.jpa.repository.JpaRepository

interface CouponTemplateJpaRepository : JpaRepository<CouponTemplateEntity, Long>
