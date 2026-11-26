package commerce.order.application

import commerce.order.domain.PaymentOutcome
import commerce.order.domain.PgPayment
import commerce.order.domain.ReconIssue
import commerce.order.domain.Reconciliation
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * 거래 대사: 구간 안에 PG 거래가 있거나 우리가 승인·취소한 결제 시도를 모아, PG 누적 상태와 우리 장부를 한 건씩 맞춥니다.
 * - PG 승인 + 우리 결론 대기 → 승인 반영(웹훅·대조를 놓친 경우)
 * - PG 승인 + 우리는 이미 포기 → 망취소(돈만 빠져나간 상태를 없앰)
 * - 그 밖의 불일치(우리만 승인, 금액·취소 누계 다름, PG에만 있음) → 기록 + 경보, 사람이 판단
 * 구간은 겹치게 돌려도 됩니다: 일치하는 건은 아무것도 하지 않고, 조치는 멱등(같은 시도 반영은 한 번, 망취소 키 고정)입니다.
 */
@Service
class ReconcileTransactionsService(
    private val pg: PaymentGatewayPort,
    private val attempts: PaymentAttemptRepository,
    private val results: PaymentResultHandler,
    private val runs: ReconciliationRepository,
    private val orders: OrderRepository,
    private val pgCancel: PgCancelHandler,
    private val tx: org.springframework.transaction.support.TransactionTemplate,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    data class Summary(val runId: Long, val checked: Int, val issues: Map<ReconIssue, Int>)

    operator fun invoke(from: Instant, to: Instant): Summary {
        val runId = runs.startRun("TRANSACTION", from, to, clock.instant())
        val candidates = (pg.transactions(from, to).map { it.attemptId } + attempts.approvedBetween(from, to) + attempts.canceledBetween(from, to)).toSortedSet()
        val issues = mutableMapOf<ReconIssue, Int>()
        candidates.forEach { id ->
            runCatching { checkOne(runId, id) }
                .onSuccess { issue -> if (issue != null) issues.merge(issue, 1, Int::plus) }
                .onFailure { log.warn("reconcile {} failed, next round", id, it) }
        }
        runs.finishRun(runId, candidates.size, issues.values.sum(), issues.toString(), clock.instant())
        return Summary(runId, candidates.size, issues)
    }

    private fun checkOne(runId: Long, id: String): ReconIssue? {
        val p = pg.snapshot(id)
        val ours = attempts.ledger(id)
        val issue = Reconciliation.compare(ours, p) ?: return null
        val action = when (issue) {
            ReconIssue.APPLY_APPROVAL -> { results.apply(id, PaymentOutcome.APPROVED); "승인 반영" }
            ReconIssue.NET_CANCEL -> { netCancel(id, p!!); "망취소 ${p.totalAmount - p.canceledAmount}원" }
            else -> "사람 확인".also { log.error("ALERT reconcile {} {} ours={} pg={}", issue, id, ours, p) }
        }
        runs.addItem(runId, ReconItem(id, issue, ours.toString(), p.toString(), action), clock.instant())
        return issue
    }

    /**
     * 우리가 이미 끝낸 주문의 승인: 남은 금액 전부를 취소합니다. 키(void:)가 시도마다 고정이라 겹쳐 돌려도 한 번만.
     * 주문 행을 잠그고 부릅니다: 같은 결제의 다른 취소(사용자 취소·보류 취소)와 한 번에 하나씩.
     */
    private fun netCancel(id: String, p: PgPayment) {
        val balance = p.totalAmount - p.canceledAmount
        if (balance > 0) {
            val orderId = attempts.find(id)!!.orderId
            tx.execute {
                orders.lock(orderId)
                pgCancel.cancel("void:$id", id, p.paymentKey, balance, "주문 종료 뒤 확인된 승인 취소(망취소)")
            }
        }
        log.error("ALERT net-cancel {} {}원: order already closed when PG approval was found", id, balance)
    }
}

/**
 * 정산 대사: 정산일(soldDate)의 PG 정산 줄과 그날 우리 순매출(승인 − 취소)을 결제 시도별로 비교합니다.
 * 알려진 한계: 우리 승인·취소 시각은 우리가 기록한 시각이라, 자정 근처 거래나 몇 시간 뒤 대사가 반영한 승인은
 * 이틀에 걸쳐 불일치로 뜰 수 있습니다(돈은 맞음). PG 승인 시각을 함께 저장하면 없앨 수 있습니다.
 * 정산은 결제 다음 날부터 조회되므로 어제 날짜로 돕니다. 수수료율은 계약마다 달라 비교하지 않고,
 * 줄마다 "지급액 = 금액 − 수수료"가 맞는지와 합계만 봅니다.
 */
@Service
class ReconcileSettlementsService(
    private val pg: PaymentGatewayPort,
    private val attempts: PaymentAttemptRepository,
    private val runs: ReconciliationRepository,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val zone = ZoneId.of("Asia/Seoul")

    data class Summary(val runId: Long, val checked: Int, val mismatched: Int, val amount: Long, val fees: Long, val payOut: Long)

    operator fun invoke(soldDate: LocalDate): Summary {
        val from = soldDate.atStartOfDay(zone).toInstant()
        val to = soldDate.plusDays(1).atStartOfDay(zone).toInstant()
        val runId = runs.startRun("SETTLEMENT", from, to, clock.instant())
        val rows = pg.settlements(soldDate)
        var mismatched = 0
        rows.filter { it.payOut != it.amount - it.fees }.forEach {
            mismatched++
            runs.addItem(runId, ReconItem(it.attemptId, ReconIssue.PAYOUT_INCONSISTENT, "-", it.toString(), "사람 확인"), clock.instant())
        }
        val pgNet = rows.groupBy { it.attemptId }.mapValues { (_, v) -> v.sumOf { it.amount } }
        val ids = (pgNet.keys + attempts.approvedBetween(from, to) + attempts.canceledBetween(from, to)).toSortedSet()
        ids.forEach { id ->
            val ours = attempts.netBetween(id, from, to)
            val theirs = pgNet[id] ?: 0
            if (ours != theirs) {
                mismatched++
                log.error("ALERT settlement {} {} ours={} pg={}", soldDate, id, ours, theirs)
                runs.addItem(runId, ReconItem(id, ReconIssue.SETTLEMENT_MISMATCH, "$ours", "$theirs", "사람 확인"), clock.instant())
            }
        }
        val s = Summary(runId, ids.size, mismatched, rows.sumOf { it.amount }, rows.sumOf { it.fees }, rows.sumOf { it.payOut })
        runs.finishRun(runId, ids.size, mismatched, "amount=${s.amount} fees=${s.fees} payOut=${s.payOut}", clock.instant())
        return s
    }
}
