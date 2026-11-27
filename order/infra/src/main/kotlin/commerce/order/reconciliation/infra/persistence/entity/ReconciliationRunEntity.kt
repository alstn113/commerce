package commerce.order.reconciliation.infra.persistence.entity

import jakarta.persistence.Entity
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
    var kind: String,
    var windowFrom: Instant,
    var windowTo: Instant,
    var startedAt: Instant,
    var finishedAt: Instant? = null,
    var checked: Int? = null,
    var mismatched: Int? = null,
    var summary: String? = null,
)
