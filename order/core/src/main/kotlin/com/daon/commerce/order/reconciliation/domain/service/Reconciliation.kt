package com.daon.commerce.order.reconciliation.domain.service

import com.daon.commerce.order.payment.domain.AttemptStatus
import com.daon.commerce.order.payment.domain.InternalPayment
import com.daon.commerce.order.payment.domain.PaymentOutcome
import com.daon.commerce.order.payment.domain.PgPayment
import com.daon.commerce.order.reconciliation.domain.ReconciliationIssue

object Reconciliation {
    fun needsDetail(
        internalPayment: InternalPayment?,
        pgApprovedAmount: Long?,
        hadCancel: Boolean,
    ): Boolean {
        if (hadCancel || pgApprovedAmount == null || internalPayment == null || !approvedInternally(internalPayment)) {
            return true
        }
        return internalPayment.amount != pgApprovedAmount
    }

    fun compare(
        internalPayment: InternalPayment?,
        pg: PgPayment?,
    ): ReconciliationIssue? {
        if (pg == null || pg.outcome != PaymentOutcome.APPROVED) {
            if (internalPayment != null && approvedInternally(internalPayment)) {
                return ReconciliationIssue.MISSING_AT_PG
            }
            return null
        }
        if (internalPayment == null || !approvedInternally(internalPayment)) {
            return comparePgOnlyApproval(internalPayment, pg)
        }
        if (internalPayment.amount != pg.totalAmount) {
            return ReconciliationIssue.AMOUNT_MISMATCH
        }
        if (internalPayment.canceledAmount != pg.canceledAmount) {
            return ReconciliationIssue.CANCEL_MISMATCH
        }
        return null
    }

    private fun comparePgOnlyApproval(
        internalPayment: InternalPayment?,
        pg: PgPayment,
    ): ReconciliationIssue? {
        if (pg.canceledAmount >= pg.totalAmount) {
            return null
        }
        if (internalPayment == null) {
            return ReconciliationIssue.UNKNOWN_PAYMENT
        }
        if (internalPayment.status.awaitingPgResult) {
            return ReconciliationIssue.APPLY_APPROVAL
        }
        return ReconciliationIssue.NET_CANCEL
    }

    private fun approvedInternally(internalPayment: InternalPayment): Boolean {
        return internalPayment.approvedAt != null ||
            internalPayment.status in setOf(AttemptStatus.APPROVED, AttemptStatus.CANCELED)
    }
}
