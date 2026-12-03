package com.commerce.order.reconciliation.application

import com.commerce.order.cancel.application.PgCancelHandler
import com.commerce.order.cancel.application.dto.PgCancelRequest
import com.commerce.order.ordering.application.OrderRepository
import com.commerce.order.payment.application.PaymentAttemptRepository
import com.commerce.order.payment.application.PaymentGateway
import com.commerce.order.payment.application.PaymentResultHandler
import com.commerce.order.payment.domain.PaymentOutcome
import com.commerce.order.payment.domain.PgPayment
import com.commerce.order.payment.domain.PgTransaction
import com.commerce.order.reconciliation.application.dto.ReconcileTransactionsCommand
import com.commerce.order.reconciliation.application.dto.ReconciliationItem
import com.commerce.order.reconciliation.application.dto.TransactionReconciliationResult
import com.commerce.order.reconciliation.domain.ReconciliationIssue
import com.commerce.order.reconciliation.domain.ReconciliationKind
import com.commerce.order.reconciliation.domain.service.Reconciliation
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Duration
import java.time.Instant

@Service
class ReconcileTransactionsService(
    private val paymentGateway: PaymentGateway,
    private val paymentAttemptRepository: PaymentAttemptRepository,
    private val paymentResultHandler: PaymentResultHandler,
    private val reconciliationRepository: ReconciliationRepository,
    private val orderRepository: OrderRepository,
    private val pgCancelHandler: PgCancelHandler,
    private val transactionTemplate: TransactionTemplate,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    operator fun invoke(
        command: ReconcileTransactionsCommand = ReconcileTransactionsCommand(),
    ): TransactionReconciliationResult {
        val to = command.to ?: clock.instant()
        val from = command.from ?: nextWindowFrom(to.minus(OVERLAP))
        return run(
            from = from,
            to = to,
        )
    }

    private fun nextWindowFrom(normalFrom: Instant): Instant {
        val kind = ReconciliationKind.TRANSACTION
        val lastFinishedTo = reconciliationRepository.lastFinishedTo(kind)
        if (lastFinishedTo == null) {
            val firstWindowFrom = reconciliationRepository.firstWindowFrom(kind) ?: return normalFrom
            return minOf(firstWindowFrom, normalFrom)
        }
        if (lastFinishedTo.isBefore(normalFrom)) {
            return lastFinishedTo.minus(OVERLAP)
        }
        return normalFrom
    }

    private fun run(from: Instant, to: Instant): TransactionReconciliationResult {
        val runId = reconciliationRepository.startRun(
            kind = ReconciliationKind.TRANSACTION,
            from = from,
            to = to,
            now = clock.instant(),
        )
        val pgTransactions = paymentGateway.transactions(
            from = from,
            to = to,
        )
        val internallyCanceled = paymentAttemptRepository
            .findCanceledBetween(
                from = from,
                to = to,
            ).toSet()
        val internallyApproved = paymentAttemptRepository.findApprovedBetween(
            from = from,
            to = to,
        )
        val candidates =
            (pgTransactions.map { transaction -> transaction.attemptId } + internallyApproved + internallyCanceled)
                .toSortedSet()
        val needsDetail = attemptsNeedingDetail(
            candidates = candidates,
            pgTransactions = pgTransactions,
            internallyCanceled = internallyCanceled,
        )
        val issues = mutableMapOf<ReconciliationIssue, Int>()
        var failed = 0
        needsDetail.forEach { attemptId ->
            try {
                val issue = checkOne(runId, attemptId)
                if (issue != null) {
                    issues.merge(issue, 1, Int::plus)
                }
            } catch (exception: Exception) {
                failed++
                log.warn("reconcile {} failed, next round", attemptId, exception)
            }
        }
        if (failed > 0) {
            log.error("ALERT reconcile run {} left {} attempts unchecked; window stays open", runId, failed)
        } else {
            reconciliationRepository.finishRun(
                runId = runId,
                checked = candidates.size,
                mismatched = issues.values.sum(),
                summary = issues.toString(),
                now = clock.instant(),
            )
        }
        return TransactionReconciliationResult(
            runId = runId,
            checked = candidates.size,
            issues = issues,
        )
    }

    private fun attemptsNeedingDetail(
        candidates: Set<String>,
        pgTransactions: List<PgTransaction>,
        internallyCanceled: Set<String>,
    ): List<String> {
        val ledgers = paymentAttemptRepository.ledgers(candidates)
        val pgApproved = pgTransactions
            .filter { transaction -> transaction.kind == PgTransaction.Kind.APPROVE }
            .associate { transaction -> transaction.attemptId to transaction.amount }
        val nonApprovalAttempts = pgTransactions
            .filter { transaction -> transaction.kind != PgTransaction.Kind.APPROVE }
            .map { transaction -> transaction.attemptId }
            .toSet()
        return candidates.filter { attemptId ->
            Reconciliation.needsDetail(
                internalPayment = ledgers[attemptId],
                pgApprovedAmount = pgApproved[attemptId],
                requiresDetail = attemptId in nonApprovalAttempts || attemptId in internallyCanceled,
            )
        }
    }

    private fun checkOne(runId: Long, attemptId: String): ReconciliationIssue? {
        val pgPayment = paymentGateway.snapshot(attemptId)
        val internalPayment = paymentAttemptRepository.ledger(attemptId)
        val issue = Reconciliation.compare(
            internalPayment = internalPayment,
            pgPayment = pgPayment,
        ) ?: return null
        val action = actOn(
            issue = issue,
            attemptId = attemptId,
            pgPayment = pgPayment,
        )
        reconciliationRepository.addItem(
            runId = runId,
            item = ReconciliationItem(
                attemptId = attemptId,
                issue = issue,
                internalSnapshot = internalPayment.toString(),
                pgSnapshot = pgPayment.toString(),
                action = action,
            ),
            now = clock.instant(),
        )
        return issue
    }

    private fun actOn(issue: ReconciliationIssue, attemptId: String, pgPayment: PgPayment?): String {
        if (issue == ReconciliationIssue.APPLY_APPROVAL) {
            paymentResultHandler.applyOutcome(
                orderId = checkNotNull(paymentAttemptRepository.find(attemptId)).orderId,
                attemptId = attemptId,
                outcome = PaymentOutcome.APPROVED,
            )
            return "승인 반영"
        }
        if (issue == ReconciliationIssue.NET_CANCEL) {
            val approvedPayment = checkNotNull(pgPayment)
            netCancel(attemptId, approvedPayment)
            return "망취소 ${approvedPayment.totalAmount - approvedPayment.canceledAmount}원"
        }
        log.error("ALERT reconcile {} {}", issue, attemptId)
        return MANUAL_REVIEW_ACTION
    }

    private fun netCancel(attemptId: String, pgPayment: PgPayment) {
        val balance = pgPayment.totalAmount - pgPayment.canceledAmount
        if (balance > 0) {
            val orderId = checkNotNull(paymentAttemptRepository.find(attemptId)).orderId
            transactionTemplate.execute {
                orderRepository.lock(orderId)
                recordVoid(
                    attemptId = attemptId,
                    pgPayment = pgPayment,
                    balance = balance,
                )
            }
            transactionTemplate.execute {
                orderRepository.lock(orderId)
                val request = recordVoid(
                    attemptId = attemptId,
                    pgPayment = pgPayment,
                    balance = balance,
                )
                pgCancelHandler.send(request)
            }
        }
        log.error("ALERT net-cancel {} {}원: order already closed when PG approval was found", attemptId, balance)
    }

    private fun recordVoid(attemptId: String, pgPayment: PgPayment, balance: Long): PgCancelRequest {
        return pgCancelHandler.record(
            key = "void:$attemptId",
            attemptId = attemptId,
            paymentKey = pgPayment.paymentKey,
            amount = balance,
            reason = NET_CANCEL_REASON,
        )
    }

    companion object {
        const val MANUAL_REVIEW_ACTION = "사람 확인"
        const val NET_CANCEL_REASON = "주문 종료 뒤 확인된 승인 취소(망취소)"
        val OVERLAP: Duration = Duration.ofHours(2)
    }
}
