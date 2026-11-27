package commerce.order.reconciliation.application.dto

import commerce.order.reconciliation.domain.ReconIssue

data class ReconItem(val attemptId: String, val issue: ReconIssue, val ours: String, val pg: String, val action: String)
