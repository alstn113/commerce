package com.daon.commerce.order.reconciliation.infra.persistence.entity

import com.daon.commerce.order.reconciliation.domain.ReconciliationKind
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

@Entity
@Table(name = "reconciliation_runs")
class ReconciliationRunEntity(
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long? = null,
    @Enumerated(EnumType.STRING)
    var kind: ReconciliationKind,
    var windowFrom: Instant,
    var windowTo: Instant,
    var startedAt: Instant,
    var finishedAt: Instant? = null,
    var checkedCount: Int? = null,
    var mismatchedCount: Int? = null,
    var summary: String? = null,
)
