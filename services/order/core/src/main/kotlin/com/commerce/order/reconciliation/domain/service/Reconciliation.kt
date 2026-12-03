package com.commerce.order.reconciliation.domain.service

import com.commerce.order.payment.domain.AttemptStatus
import com.commerce.order.payment.domain.InternalPayment
import com.commerce.order.payment.domain.PaymentOutcome
import com.commerce.order.payment.domain.PgPayment
import com.commerce.order.reconciliation.domain.ReconciliationIssue

object Reconciliation {
    fun needsDetail(internalPayment: InternalPayment?, pgApprovedAmount: Long?, requiresDetail: Boolean): Boolean {
        if (requiresDetail ||
            pgApprovedAmount == null ||
            internalPayment == null ||
            !approvedInternally(internalPayment)
        ) {
            return true
        }
        return internalPayment.amount != pgApprovedAmount
    }

    fun compare(internalPayment: InternalPayment?, pgPayment: PgPayment?): ReconciliationIssue? {
        if (pgPayment == null || !pgPayment.wasApproved) {
            if (internalPayment != null && approvedInternally(internalPayment)) {
                return ReconciliationIssue.MISSING_AT_PG
            }
            return null
        }
        if (internalPayment == null || !approvedInternally(internalPayment)) {
            return comparePgOnlyApproval(internalPayment, pgPayment)
        }
        if (internalPayment.amount != pgPayment.totalAmount) {
            return ReconciliationIssue.AMOUNT_MISMATCH
        }
        if (internalPayment.canceledAmount != pgPayment.canceledAmount) {
            return ReconciliationIssue.CANCEL_MISMATCH
        }
        return null
    }

    private fun comparePgOnlyApproval(internalPayment: InternalPayment?, pgPayment: PgPayment): ReconciliationIssue? {
        if (internalPayment != null && internalPayment.status.awaitingPgResult) {
            if (pgPayment.outcomeFor(internalPayment.amount) == PaymentOutcome.APPROVED) {
                return ReconciliationIssue.APPLY_APPROVAL
            }
            if (internalPayment.amount != pgPayment.totalAmount) {
                return ReconciliationIssue.AMOUNT_MISMATCH
            }
            return ReconciliationIssue.CANCEL_MISMATCH
        }
        if (pgPayment.canceledAmount >= pgPayment.totalAmount) {
            return null
        }
        if (internalPayment == null) {
            return ReconciliationIssue.UNKNOWN_PAYMENT
        }
        return ReconciliationIssue.NET_CANCEL
    }

    private fun approvedInternally(internalPayment: InternalPayment): Boolean {
        return internalPayment.approvedAt != null ||
            internalPayment.status in setOf(AttemptStatus.APPROVED, AttemptStatus.CANCELED)
    }
}
