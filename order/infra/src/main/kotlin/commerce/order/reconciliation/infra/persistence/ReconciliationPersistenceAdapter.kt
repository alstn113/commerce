package commerce.order.reconciliation.infra.persistence

import commerce.order.reconciliation.application.dto.ReconItem
import commerce.order.reconciliation.application.port.ReconciliationRepository
import commerce.order.reconciliation.infra.persistence.entity.ReconciliationItemEntity
import commerce.order.reconciliation.infra.persistence.entity.ReconciliationRunEntity
import commerce.order.reconciliation.infra.persistence.repository.ReconciliationRunJpaRepository
import jakarta.persistence.EntityManager
import org.springframework.data.domain.Limit
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

@Repository
@Transactional
class ReconciliationPersistenceAdapter(
    private val runs: ReconciliationRunJpaRepository,
    private val entityManager: EntityManager,
) : ReconciliationRepository {
    override fun startRun(kind: String, from: Instant, to: Instant, now: Instant): Long {
        val run = ReconciliationRunEntity(kind = kind, windowFrom = from, windowTo = to, startedAt = now)
        entityManager.persist(run)
        entityManager.flush()
        return checkNotNull(run.id) { "reconciliation run id not generated" }
    }

    override fun addItem(runId: Long, item: ReconItem, now: Instant) {
        entityManager.persist(ReconciliationItemEntity.from(runId, item, now))
        entityManager.flush()
    }

    override fun finishedWindowsFrom(kind: String, from: Instant): List<Instant> = runs.findFinishedWindowsFrom(kind, from)

    override fun lastFinishedTo(kind: String): Instant? = runs.findFinishedTo(kind, Limit.of(1)).firstOrNull()

    override fun finishRun(runId: Long, checked: Int, mismatched: Int, summary: String, now: Instant) {
        runs.finish(runId, checked, mismatched, summary.take(500), now)
    }
}
