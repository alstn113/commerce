package com.commerce.coupon.common.infra.persistence.entity

import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table

@Entity
@Table(name = "coupon_issuance_counters")
class CouponIssuanceCounterEntity(
    @Id
    var templateId: Long,
    var issuedCount: Int,
)
