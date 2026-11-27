package commerce.order.reconciliation.application

import commerce.order.payment.application.port.PaymentAttemptRepository
import commerce.order.payment.application.port.PaymentGatewayPort
import commerce.order.payment.domain.PgSettlement
import commerce.order.reconciliation.application.dto.ReconcileSettlementsCommand
import commerce.order.reconciliation.application.dto.ReconciliationItem
import commerce.order.reconciliation.application.dto.SettlementReconciliationResult
import commerce.order.reconciliation.application.port.ReconciliationRepository
import commerce.order.reconciliation.domain.ReconciliationIssue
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
                kind = KIND,
                from = oldest.atStartOfDay(ZONE).toInstant(),
            ).map { windowFrom -> LocalDate.ofInstant(windowFrom, ZONE) }
            .toSet()
        return generateSequence(oldest) { day -> day.plusDays(1) }
            .takeWhile { day -> !day.isAfter(yesterday) }
            .filter { day -> day !in finishedDays }
            .mapNotNull { day -> runOrAlert(day) }
            .toList()
    }

    private fun runOrAlert(day: LocalDate): SettlementReconciliationResult? {
        return runCatching { run(day) }
            .onFailure { exception ->
                log.error("ALERT settlement reconcile {} failed, will retry next run", day, exception)
            }.getOrNull()
    }

    private fun run(soldDate: LocalDate): SettlementReconciliationResult {
        val from = soldDate.atStartOfDay(ZONE).toInstant()
        val to = soldDate.plusDays(1).atStartOfDay(ZONE).toInstant()
        if (!soldDate.isBefore(LocalDate.ofInstant(clock.instant(), ZONE))) {
            return SettlementReconciliationResult.unfinished()
        }
        val settlements = paymentGatewayPort.settlements(soldDate)
        val ourAttemptIds = paymentAttemptRepository.approvedBetween(
            from = from,
            to = to,
        ) +
            paymentAttemptRepository.canceledBetween(
                from = from,
                to = to,
            )
        if (settlements.isEmpty() && hasOurNet(ourAttemptIds, from, to)) {
            log.warn("settlement {} not ready at PG ({} of our attempts), will retry", soldDate, ourAttemptIds.size)
            return SettlementReconciliationResult.unfinished()
        }
        val runId = reconciliationRepository.startRun(
            kind = KIND,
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
        const val KIND = "SETTLEMENT"
        const val MAX_CATCH_UP_DAYS = 31L
        const val MANUAL_REVIEW_ACTION = "사람 확인"
        val ZONE: ZoneId = ZoneId.of("Asia/Seoul")
    }
}
