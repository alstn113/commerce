package com.commerce.order.reconciliation.infra.persistence.repository

import com.commerce.order.reconciliation.domain.ReconciliationKind
import com.commerce.order.reconciliation.infra.persistence.entity.ReconciliationRunEntity
import org.springframework.data.domain.Limit
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import java.time.Instant

interface ReconciliationRunJpaRepository : JpaRepository<ReconciliationRunEntity, Long> {
    @Query("select min(run.windowFrom) from ReconciliationRunEntity run where run.kind = :kind")
    fun findFirstWindowFrom(kind: ReconciliationKind): Instant?

    @Query(
        """
        select distinct run.windowFrom from ReconciliationRunEntity run
        where run.kind = :kind and run.finishedAt is not null and run.windowFrom >= :from
        """,
    )
    fun findFinishedWindowsFrom(kind: ReconciliationKind, from: Instant): List<Instant>

    @Query(
        """
        select run.windowTo from ReconciliationRunEntity run
        where run.kind = :kind and run.finishedAt is not null
        order by run.windowTo desc
        """,
    )
    fun findFinishedTo(kind: ReconciliationKind, limit: Limit): List<Instant>

    @Modifying
    @Query(
        """
        update ReconciliationRunEntity run
        set run.finishedAt = :now, run.checkedCount = :checked, run.mismatchedCount = :mismatched, run.summary = :summary
        where run.id = :id
        """,
    )
    fun finish(
        id: Long,
        checked: Int,
        mismatched: Int,
        summary: String,
        now: Instant,
    ): Int
}
