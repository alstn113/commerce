package com.commerce.order.reconciliation.infra.persistence

import com.commerce.order.reconciliation.application.ReconciliationRepository
import com.commerce.order.reconciliation.application.dto.ReconciliationItem
import com.commerce.order.reconciliation.domain.ReconciliationKind
import com.commerce.order.reconciliation.infra.persistence.entity.ReconciliationItemEntity
import com.commerce.order.reconciliation.infra.persistence.entity.ReconciliationRunEntity
import com.commerce.order.reconciliation.infra.persistence.repository.ReconciliationRunJpaRepository
import jakarta.persistence.EntityManager
import org.springframework.data.domain.Limit
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

@Repository
@Transactional
class ReconciliationPersistenceAdapter(
    private val reconciliationRunJpaRepository: ReconciliationRunJpaRepository,
    private val entityManager: EntityManager,
) : ReconciliationRepository {
    override fun startRun(
        kind: ReconciliationKind,
        from: Instant,
        to: Instant,
        now: Instant,
    ): Long {
        val run = ReconciliationRunEntity(
            kind = kind,
            windowFrom = from,
            windowTo = to,
            startedAt = now,
        )
        entityManager.persist(run)
        entityManager.flush()
        return checkNotNull(run.id) { "reconciliation run id not generated" }
    }

    override fun addItem(runId: Long, item: ReconciliationItem, now: Instant) {
        entityManager.persist(
            ReconciliationItemEntity.of(
                runId = runId,
                item = item,
                now = now,
            ),
        )
        entityManager.flush()
    }

    override fun finishedWindowsFrom(kind: ReconciliationKind, from: Instant): List<Instant> {
        return reconciliationRunJpaRepository.findFinishedWindowsFrom(
            kind = kind,
            from = from,
        )
    }

    override fun firstWindowFrom(kind: ReconciliationKind): Instant? {
        return reconciliationRunJpaRepository.findFirstWindowFrom(kind)
    }

    override fun lastFinishedTo(kind: ReconciliationKind): Instant? {
        return reconciliationRunJpaRepository
            .findFinishedTo(
                kind = kind,
                limit = Limit.of(1),
            ).firstOrNull()
    }

    override fun finishRun(
        runId: Long,
        checked: Int,
        mismatched: Int,
        summary: String,
        now: Instant,
    ) {
        reconciliationRunJpaRepository.finish(
            id = runId,
            checked = checked,
            mismatched = mismatched,
            summary = summary.take(SUMMARY_MAX_LENGTH),
            now = now,
        )
    }

    companion object {
        const val SUMMARY_MAX_LENGTH = 500
    }
}
