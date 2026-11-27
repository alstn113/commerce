package com.daon.commerce.order.reconciliation.application.dto

data class SettlementReconciliationResult(
    val runId: Long,
    val checked: Int,
    val mismatched: Int,
    val amount: Long,
    val fees: Long,
    val payOut: Long,
    val finished: Boolean = true,
) {
    companion object {
        fun unfinished(): SettlementReconciliationResult {
            return SettlementReconciliationResult(
                runId = 0,
                checked = 0,
                mismatched = 0,
                amount = 0,
                fees = 0,
                payOut = 0,
                finished = false,
            )
        }
    }
}
