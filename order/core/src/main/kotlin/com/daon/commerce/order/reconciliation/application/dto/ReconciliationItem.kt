package com.daon.commerce.order.reconciliation.application.dto

import com.daon.commerce.order.reconciliation.domain.ReconciliationIssue

data class ReconciliationItem(
    val attemptId: String,
    val issue: ReconciliationIssue,
    val internalSnapshot: String,
    val pgSnapshot: String,
    val action: String,
)
