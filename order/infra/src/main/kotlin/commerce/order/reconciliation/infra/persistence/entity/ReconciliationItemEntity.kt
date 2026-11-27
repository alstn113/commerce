package commerce.order.reconciliation.infra.persistence.entity

import commerce.order.reconciliation.application.dto.ReconItem
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

@Entity
@Table(name = "reconciliation_items")
class ReconciliationItemEntity(
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long? = null,
    var runId: Long,
    var attemptId: String,
    var issue: String,
    var ours: String,
    var pg: String,
    var action: String,
    var createdAt: Instant,
) {
    companion object {
        fun from(runId: Long, item: ReconItem, now: Instant) =
            ReconciliationItemEntity(
                runId = runId,
                attemptId = item.attemptId,
                issue = item.issue.name,
                ours = item.ours.take(500),
                pg = item.pg.take(500),
                action = item.action.take(200),
                createdAt = now,
            )
    }
}
