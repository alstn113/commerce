package commerce.order.application.dto

import commerce.order.domain.ReconIssue

data class ReconItem(val attemptId: String, val issue: ReconIssue, val ours: String, val pg: String, val action: String)
