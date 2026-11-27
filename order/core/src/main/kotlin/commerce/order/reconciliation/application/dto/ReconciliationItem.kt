package commerce.order.reconciliation.application.dto

import commerce.order.reconciliation.domain.ReconciliationIssue

data class ReconciliationItem(
    val attemptId: String,
    val issue: ReconciliationIssue,
    val ours: String,
    val pgSnapshot: String,
    val action: String,
)
