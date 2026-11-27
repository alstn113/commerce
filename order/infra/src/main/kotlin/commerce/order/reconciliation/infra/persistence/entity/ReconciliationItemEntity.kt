package commerce.order.reconciliation.infra.persistence.entity

import commerce.order.reconciliation.application.dto.ReconciliationItem
import jakarta.persistence.Column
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
    @Column(name = "pg")
    var pgSnapshot: String,
    var action: String,
    var createdAt: Instant,
) {
    companion object {
        const val VALUE_MAX_LENGTH = 500
        const val ACTION_MAX_LENGTH = 200

        fun from(
            runId: Long,
            item: ReconciliationItem,
            now: Instant,
        ): ReconciliationItemEntity {
            return ReconciliationItemEntity(
                runId = runId,
                attemptId = item.attemptId,
                issue = item.issue.name,
                ours = item.ours.take(VALUE_MAX_LENGTH),
                pgSnapshot = item.pgSnapshot.take(VALUE_MAX_LENGTH),
                action = item.action.take(ACTION_MAX_LENGTH),
                createdAt = now,
            )
        }
    }
}
