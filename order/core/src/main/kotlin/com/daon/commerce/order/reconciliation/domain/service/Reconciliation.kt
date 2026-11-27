package com.daon.commerce.order.reconciliation.domain.service

import com.daon.commerce.order.payment.domain.AttemptStatus
import com.daon.commerce.order.payment.domain.OurPayment
import com.daon.commerce.order.payment.domain.PaymentOutcome
import com.daon.commerce.order.payment.domain.PgPayment
import com.daon.commerce.order.reconciliation.domain.ReconciliationIssue

object Reconciliation {
    fun needsDetail(
        ours: OurPayment?,
        pgApprovedAmount: Long?,
        hadCancel: Boolean,
    ): Boolean {
        if (hadCancel || pgApprovedAmount == null || ours == null || !approvedByUs(ours)) {
            return true
        }
        return ours.amount != pgApprovedAmount
    }

    fun compare(
        ours: OurPayment?,
        pg: PgPayment?,
    ): ReconciliationIssue? {
        if (pg == null || pg.outcome != PaymentOutcome.APPROVED) {
            if (ours != null && approvedByUs(ours)) {
                return ReconciliationIssue.MISSING_AT_PG
            }
            return null
        }
        if (ours == null || !approvedByUs(ours)) {
            return comparePgOnlyApproval(ours, pg)
        }
        if (ours.amount != pg.totalAmount) {
            return ReconciliationIssue.AMOUNT_MISMATCH
        }
        if (ours.canceledAmount != pg.canceledAmount) {
            return ReconciliationIssue.CANCEL_MISMATCH
        }
        return null
    }

    private fun comparePgOnlyApproval(
        ours: OurPayment?,
        pg: PgPayment,
    ): ReconciliationIssue? {
        if (pg.canceledAmount >= pg.totalAmount) {
            return null
        }
        if (ours == null) {
            return ReconciliationIssue.UNKNOWN_PAYMENT
        }
        if (ours.status.awaitingPgResult) {
            return ReconciliationIssue.APPLY_APPROVAL
        }
        return ReconciliationIssue.NET_CANCEL
    }

    private fun approvedByUs(ours: OurPayment): Boolean {
        return ours.approvedAt != null || ours.status in setOf(AttemptStatus.APPROVED, AttemptStatus.CANCELED)
    }
}
