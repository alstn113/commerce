package com.daon.commerce.order.reconciliation.domain

enum class ReconciliationIssue {
    APPLY_APPROVAL,
    NET_CANCEL,
    UNKNOWN_PAYMENT,
    MISSING_AT_PG,
    AMOUNT_MISMATCH,
    CANCEL_MISMATCH,
    SETTLEMENT_MISMATCH,
    PAYOUT_INCONSISTENT,
}
