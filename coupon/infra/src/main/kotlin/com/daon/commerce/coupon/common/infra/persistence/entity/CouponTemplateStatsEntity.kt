package com.daon.commerce.coupon.common.infra.persistence.entity

import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table

@Entity
@Table(name = "coupon_template_stats")
class CouponTemplateStatsEntity(
    @Id
    var templateId: Long,
    var issueCount: Int,
)
