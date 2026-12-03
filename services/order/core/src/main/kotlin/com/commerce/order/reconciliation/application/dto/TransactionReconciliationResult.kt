package com.commerce.order.reconciliation.application.dto

import com.commerce.order.reconciliation.domain.ReconciliationIssue

data class TransactionReconciliationResult(val checked: Int, val issues: Map<ReconciliationIssue, Int>)
