package com.daon.commerce.order.reconciliation.application.dto

import com.daon.commerce.order.reconciliation.domain.ReconciliationIssue

data class TransactionReconciliationResult(
    val runId: Long,
    val checked: Int,
    val issues: Map<ReconciliationIssue, Int>,
)
