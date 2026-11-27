package com.daon.commerce.order.reconciliation.application

import com.daon.commerce.order.payment.application.port.PaymentAttemptRepository
import com.daon.commerce.order.payment.application.port.PaymentGatewayPort
import com.daon.commerce.order.payment.domain.PgSettlement
import com.daon.commerce.order.reconciliation.application.dto.ReconcileSettlementsCommand
import com.daon.commerce.order.reconciliation.application.dto.ReconciliationItem
import com.daon.commerce.order.reconciliation.application.dto.SettlementReconciliationResult
import com.daon.commerce.order.reconciliation.application.port.ReconciliationRepository
import com.daon.commerce.order.reconciliation.domain.ReconciliationIssue
import com.daon.commerce.order.reconciliation.domain.ReconciliationKind
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

@Service
class ReconcileSettlementsService(
    private val paymentGatewayPort: PaymentGatewayPort,
    private val paymentAttemptRepository: PaymentAttemptRepository,
    private val reconciliationRepository: ReconciliationRepository,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    operator fun invoke(
        command: ReconcileSettlementsCommand = ReconcileSettlementsCommand(),
    ): List<SettlementReconciliationResult> {
        val soldDate = command.soldDate
        if (soldDate != null) {
            return listOf(run(soldDate))
        }
        val yesterday = LocalDate.ofInstant(clock.instant(), ZONE).minusDays(1)
        val oldest = yesterday.minusDays(MAX_CATCH_UP_DAYS - 1)
        val finishedDays = reconciliationRepository
            .finishedWindowsFrom(
                kind = ReconciliationKind.SETTLEMENT,
                from = oldest.atStartOfDay(ZONE).toInstant(),
            ).map { windowFrom -> LocalDate.ofInstant(windowFrom, ZONE) }
            .toSet()
        return generateSequence(oldest) { day -> day.plusDays(1) }
            .takeWhile { day -> !day.isAfter(yesterday) }
            .filter { day -> day !in finishedDays }
            .mapNotNull { day -> runDay(day) }
            .toList()
    }

    private fun runDay(day: LocalDate): SettlementReconciliationResult? {
        try {
            return run(day)
        } catch (exception: Exception) {
            log.error("ALERT settlement reconcile {} failed, will retry next run", day, exception)
            return null
        }
    }

    private fun run(soldDate: LocalDate): SettlementReconciliationResult {
        val from = soldDate.atStartOfDay(ZONE).toInstant()
        val to = soldDate.plusDays(1).atStartOfDay(ZONE).toInstant()
        if (!soldDate.isBefore(LocalDate.ofInstant(clock.instant(), ZONE))) {
            return SettlementReconciliationResult.unfinished()
        }
        val settlements = paymentGatewayPort.settlements(soldDate)
        val ourAttemptIds = paymentAttemptRepository.findApprovedBetween(
            from = from,
            to = to,
        ) +
            paymentAttemptRepository.findCanceledBetween(
                from = from,
                to = to,
            )
        if (settlements.isEmpty() && hasOurNet(ourAttemptIds, from, to)) {
            log.warn("settlement {} not ready at PG ({} of our attempts), will retry", soldDate, ourAttemptIds.size)
            return SettlementReconciliationResult.unfinished()
        }
        val runId = reconciliationRepository.startRun(
            kind = ReconciliationKind.SETTLEMENT,
            from = from,
            to = to,
            now = clock.instant(),
        )
        var mismatched = 0
        settlements
            .filter { settlement -> !settlement.payOutConsistent }
            .forEach { settlement ->
                mismatched++
                addItem(
                    runId = runId,
                    item = ReconciliationItem(
                        attemptId = settlement.attemptId,
                        issue = ReconciliationIssue.PAYOUT_INCONSISTENT,
                        ours = "-",
                        pgSnapshot = settlement.toString(),
                        action = MANUAL_REVIEW_ACTION,
                    ),
                )
            }
        val pgNetByAttempt = settlements
            .groupBy { settlement -> settlement.attemptId }
            .mapValues { (_, attemptSettlements) -> attemptSettlements.sumOf { settlement -> settlement.amount } }
        val attemptIds = (pgNetByAttempt.keys + ourAttemptIds).toSortedSet()
        attemptIds.forEach { attemptId ->
            val ours = paymentAttemptRepository.netBetween(
                id = attemptId,
                from = from,
                to = to,
            )
            val theirs = pgNetByAttempt[attemptId] ?: 0
            if (ours != theirs) {
                mismatched++
                log.error("ALERT settlement {} {} ours={} pg={}", soldDate, attemptId, ours, theirs)
                addItem(
                    runId = runId,
                    item = ReconciliationItem(
                        attemptId = attemptId,
                        issue = ReconciliationIssue.SETTLEMENT_MISMATCH,
                        ours = "$ours",
                        pgSnapshot = "$theirs",
                        action = MANUAL_REVIEW_ACTION,
                    ),
                )
            }
        }
        val result = summarize(
            runId = runId,
            checked = attemptIds.size,
            mismatched = mismatched,
            settlements = settlements,
        )
        reconciliationRepository.finishRun(
            runId = runId,
            checked = attemptIds.size,
            mismatched = mismatched,
            summary = "amount=${result.amount} fees=${result.fees} payOut=${result.payOut}",
            now = clock.instant(),
        )
        return result
    }

    private fun hasOurNet(
        attemptIds: List<String>,
        from: Instant,
        to: Instant,
    ): Boolean {
        return attemptIds.any { attemptId ->
            paymentAttemptRepository.netBetween(
                id = attemptId,
                from = from,
                to = to,
            ) != 0L
        }
    }

    private fun addItem(
        runId: Long,
        item: ReconciliationItem,
    ) {
        reconciliationRepository.addItem(
            runId = runId,
            item = item,
            now = clock.instant(),
        )
    }

    private fun summarize(
        runId: Long,
        checked: Int,
        mismatched: Int,
        settlements: List<PgSettlement>,
    ): SettlementReconciliationResult {
        return SettlementReconciliationResult(
            runId = runId,
            checked = checked,
            mismatched = mismatched,
            amount = settlements.sumOf { settlement -> settlement.amount },
            fees = settlements.sumOf { settlement -> settlement.fees },
            payOut = settlements.sumOf { settlement -> settlement.payOut },
        )
    }

    companion object {
        const val MAX_CATCH_UP_DAYS = 31L
        const val MANUAL_REVIEW_ACTION = "사람 확인"
        val ZONE: ZoneId = ZoneId.of("Asia/Seoul")
    }
}
