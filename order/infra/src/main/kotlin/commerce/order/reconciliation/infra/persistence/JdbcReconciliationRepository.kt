package commerce.order.reconciliation.infra.persistence

import commerce.order.common.infra.persistence.lastId
import commerce.order.common.infra.persistence.ts
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.time.Instant

@Repository
class JdbcReconciliationRepository(private val db: JdbcClient) : commerce.order.reconciliation.application.port.ReconciliationRepository {
    override fun startRun(kind: String, from: Instant, to: Instant, now: Instant): Long {
        db.sql("INSERT INTO reconciliation_runs(kind, window_from, window_to, started_at) VALUES (?, ?, ?, ?)").params(kind, from.ts(), to.ts(), now.ts()).update()
        return db.lastId()
    }

    override fun addItem(runId: Long, item: commerce.order.reconciliation.application.dto.ReconItem, now: Instant) {
        db.sql("INSERT INTO reconciliation_items(run_id, attempt_id, issue, ours, pg, action, created_at) VALUES (?, ?, ?, ?, ?, ?, ?)")
            .params(runId, item.attemptId, item.issue.name, item.ours.take(500), item.pg.take(500), item.action.take(200), now.ts()).update()
    }

    override fun finishedWindowsFrom(kind: String, from: Instant): List<Instant> =
        db.sql("SELECT DISTINCT window_from FROM reconciliation_runs WHERE kind = ? AND finished_at IS NOT NULL AND window_from >= ?")
            .params(kind, from.ts()).query { rs, _ -> rs.getTimestamp(1).toInstant() }.list()

    override fun lastFinishedTo(kind: String): Instant? =
        db.sql("SELECT window_to FROM reconciliation_runs WHERE kind = ? AND finished_at IS NOT NULL ORDER BY window_to DESC LIMIT 1").param(kind)
            .query { rs, _ -> rs.getTimestamp(1).toInstant() }.optional().orElse(null)

    override fun finishRun(runId: Long, checked: Int, mismatched: Int, summary: String, now: Instant) {
        db.sql("UPDATE reconciliation_runs SET finished_at = ?, checked = ?, mismatched = ?, summary = ? WHERE id = ?")
            .params(now.ts(), checked, mismatched, summary.take(500), runId).update()
    }
}
