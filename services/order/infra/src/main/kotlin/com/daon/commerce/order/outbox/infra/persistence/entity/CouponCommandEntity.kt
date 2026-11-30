package com.daon.commerce.order.outbox.infra.persistence.entity

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

@Entity
@Table(name = "coupon_commands")
class CouponCommandEntity(
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long? = null,
    var orderId: Long,
    var command: String,
    var usageId: String,
    @Column(columnDefinition = "TEXT")
    var payload: String,
    @Enumerated(EnumType.STRING)
    var status: CouponCommandStatus,
    var attempts: Int = 0,
    var nextAttemptAt: Instant,
    var lastResult: String? = null,
    var createdAt: Instant,
    var leaseToken: String? = null,
    var leaseUntil: Instant? = null,
)
