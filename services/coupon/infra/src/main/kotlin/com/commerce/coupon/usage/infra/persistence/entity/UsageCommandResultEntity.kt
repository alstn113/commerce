package com.commerce.coupon.usage.infra.persistence.entity

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.IdClass
import jakarta.persistence.Table
import java.time.Instant

@Entity
@Table(name = "coupon_usage_command_results")
@IdClass(CouponUsageCommandId::class)
class UsageCommandResultEntity(
    @Id
    var usageId: String,
    @Id
    var sequence: Int,
    var command: String,
    @Column(columnDefinition = "CHAR(64)")
    var requestHash: String,
    var responseStatus: Int,
    @Column(columnDefinition = "TEXT")
    var responseBody: String,
    var createdAt: Instant,
)
