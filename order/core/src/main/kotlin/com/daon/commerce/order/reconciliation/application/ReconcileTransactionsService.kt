package com.daon.commerce.order.reconciliation.application

import com.daon.commerce.order.cancel.application.PgCancelHandler
import com.daon.commerce.order.cancel.application.dto.PgCancelRequest
import com.daon.commerce.order.ordering.application.port.OrderRepository
import com.daon.commerce.order.payment.application.PaymentResultHandler
import com.daon.commerce.order.payment.application.port.PaymentAttemptRepository
import com.daon.commerce.order.payment.application.port.PaymentGatewayPort
import com.daon.commerce.order.payment.domain.InternalPayment
import com.daon.commerce.order.payment.domain.PaymentOutcome
import com.daon.commerce.order.payment.domain.PgPayment
import com.daon.commerce.order.payment.domain.PgTransaction
import com.daon.commerce.order.reconciliation.application.dto.ReconcileTransactionsCommand
import com.daon.commerce.order.reconciliation.application.dto.ReconciliationItem
import com.daon.commerce.order.reconciliation.application.dto.TransactionReconciliationResult
import com.daon.commerce.order.reconciliation.application.port.ReconciliationRepository
import com.daon.commerce.order.reconciliation.domain.ReconciliationIssue
import com.daon.commerce.order.reconciliation.domain.ReconciliationKind
import com.daon.commerce.order.reconciliation.domain.service.Reconciliation
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Duration
import java.time.Instant

@Service
class ReconcileTransactionsService(
    private val paymentGatewayPort: PaymentGatewayPort,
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
        val normalFrom = to.minus(OVERLAP)
        val lastFinishedTo = reconciliationRepository.lastFinishedTo(ReconciliationKind.TRANSACTION)
        val from = command.from ?: catchUpFrom(
            lastFinishedTo = lastFinishedTo,
            normalFrom = normalFrom,
        )
        return run(
            from = from,
            to = to,
        )
    }

    private fun catchUpFrom(
        lastFinishedTo: Instant?,
        normalFrom: Instant,
    ): Instant {
        if (lastFinishedTo != null && lastFinishedTo.isBefore(normalFrom)) {
            return lastFinishedTo.minus(OVERLAP)
        }
        return normalFrom
    }

    private fun run(
        from: Instant,
        to: Instant,
    ): TransactionReconciliationResult {
        val runId = reconciliationRepository.startRun(
            kind = ReconciliationKind.TRANSACTION,
            from = from,
            to = to,
            now = clock.instant(),
        )
        val pgTransactions = paymentGatewayPort.transactions(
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
        val ledgers = paymentAttemptRepository.ledgers(candidates)
        val pgApproved = pgTransactions
            .filter { transaction -> transaction.kind == PgTransaction.Kind.APPROVE }
            .associate { transaction -> transaction.attemptId to transaction.amount }
        val pgCanceled = pgTransactions
            .filter { transaction -> transaction.kind == PgTransaction.Kind.CANCEL }
            .map { transaction -> transaction.attemptId }
            .toSet()
        val issues = mutableMapOf<ReconciliationIssue, Int>()
        var failed = 0
        candidates
            .filter { attemptId ->
                Reconciliation.needsDetail(
                    internalPayment = ledgers[attemptId],
                    pgApprovedAmount = pgApproved[attemptId],
                    hadCancel = attemptId in pgCanceled || attemptId in internallyCanceled,
                )
            }.forEach { attemptId ->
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

    private fun checkOne(
        runId: Long,
        attemptId: String,
    ): ReconciliationIssue? {
        val pgPayment = paymentGatewayPort.snapshot(attemptId)
        val internalPayment = paymentAttemptRepository.ledger(attemptId)
        val issue = Reconciliation.compare(
            internalPayment = internalPayment,
            pg = pgPayment,
        ) ?: return null
        val action = actOn(
            issue = issue,
            attemptId = attemptId,
            internalPayment = internalPayment,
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

    private fun actOn(
        issue: ReconciliationIssue,
        attemptId: String,
        internalPayment: InternalPayment?,
        pgPayment: PgPayment?,
    ): String {
        if (issue == ReconciliationIssue.APPLY_APPROVAL) {
            paymentResultHandler.apply(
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
        log.error("ALERT reconcile {} {} internal={} pg={}", issue, attemptId, internalPayment, pgPayment)
        return MANUAL_REVIEW_ACTION
    }

    private fun netCancel(
        attemptId: String,
        pgPayment: PgPayment,
    ) {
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

    private fun recordVoid(
        attemptId: String,
        pgPayment: PgPayment,
        balance: Long,
    ): PgCancelRequest {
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
