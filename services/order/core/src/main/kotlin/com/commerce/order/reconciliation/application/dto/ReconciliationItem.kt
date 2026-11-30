package com.commerce.order.reconciliation.application.dto

import com.commerce.order.reconciliation.domain.ReconciliationIssue

data class ReconciliationItem(
    val attemptId: String,
    val issue: ReconciliationIssue,
    val internalSnapshot: String,
    val pgSnapshot: String,
    val action: String,
)
