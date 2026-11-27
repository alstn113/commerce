package com.daon.commerce.order.reconciliation.application.port

import com.daon.commerce.order.reconciliation.application.dto.ReconciliationItem
import com.daon.commerce.order.reconciliation.domain.ReconciliationKind
import java.time.Instant

interface ReconciliationRepository {
    fun startRun(
        kind: ReconciliationKind,
        from: Instant,
        to: Instant,
        now: Instant,
    ): Long

    fun addItem(
        runId: Long,
        item: ReconciliationItem,
        now: Instant,
    )

    fun finishRun(
        runId: Long,
        checked: Int,
        mismatched: Int,
        summary: String,
        now: Instant,
    )

    fun lastFinishedTo(kind: ReconciliationKind): Instant?

    fun finishedWindowsFrom(
        kind: ReconciliationKind,
        from: Instant,
    ): List<Instant>
}
