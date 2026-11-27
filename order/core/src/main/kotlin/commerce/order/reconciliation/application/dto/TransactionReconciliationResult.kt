package commerce.order.reconciliation.application.dto

import commerce.order.reconciliation.domain.ReconciliationIssue

data class TransactionReconciliationResult(
    val runId: Long,
    val checked: Int,
    val issues: Map<ReconciliationIssue, Int>,
)
