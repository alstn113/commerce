package commerce.order.reconciliation.application

import commerce.order.cancel.application.PgCancelHandler
import commerce.order.order.application.port.OrderRepository
import commerce.order.payment.application.PaymentResultHandler
import commerce.order.payment.application.port.PaymentAttemptRepository
import commerce.order.payment.application.port.PaymentGatewayPort
import commerce.order.payment.domain.PaymentOutcome
import commerce.order.payment.domain.PgPayment
import commerce.order.payment.domain.PgTransaction
import commerce.order.reconciliation.application.dto.ReconItem
import commerce.order.reconciliation.application.port.ReconciliationRepository
import commerce.order.reconciliation.domain.ReconIssue
import commerce.order.reconciliation.domain.service.Reconciliation
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Instant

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

    companion object {
        const val KIND = "TRANSACTION"
        val OVERLAP: java.time.Duration = java.time.Duration.ofHours(2)
    }

    /**
     * @param from null이면 정기 회차: 보통은 최근 2시간(늦게 목록에 뜬 거래도 다음 회차가 잡도록 겹침).
     *   앞 회차가 밀려 그보다 앞에서 끝났으면 거기서부터 이어서 봅니다: 고정 2시간만 보면 밀린 동안의 구간이 영영 안 보입니다.
     */
    operator fun invoke(from: Instant? = null, to: Instant = clock.instant()): Summary {
        val normal = to.minus(OVERLAP)
        val last = runs.lastFinishedTo(KIND)
        // 따라잡을 때도 겹침을 둡니다: 지난 회차 끝 바로 앞 거래는 그 회차가 한 번밖에 못 봤을 수 있습니다(목록에 늦게 뜬 거래).
        return run(from ?: if (last != null && last.isBefore(normal)) last.minus(OVERLAP) else normal, to)
    }

    private fun run(from: Instant, to: Instant): Summary {
        val runId = runs.startRun(KIND, from, to, clock.instant())
        val txs = pg.transactions(from, to)
        val canceledByUs = attempts.canceledBetween(from, to).toSet()
        val candidates = (txs.map { it.attemptId } + attempts.approvedBetween(from, to) + canceledByUs).toSortedSet()
        val ledgers = attempts.ledgers(candidates)
        val pgApproved = txs.filter { it.kind == PgTransaction.Kind.APPROVE }.associate { it.attemptId to it.amount }
        val pgCanceled = txs.filter { it.kind == PgTransaction.Kind.CANCEL }.map { it.attemptId }.toSet()
        val issues = mutableMapOf<ReconIssue, Int>()
        var failed = 0
        candidates.filter { Reconciliation.needsDetail(ledgers[it], pgApproved[it], it in pgCanceled || it in canceledByUs) }.forEach { id ->
            runCatching { checkOne(runId, id) }
                .onSuccess { issue -> if (issue != null) issues.merge(issue, 1, Int::plus) }
                .onFailure { failed++; log.warn("reconcile {} failed, next round", id, it) }
        }
        // 못 본 건이 있으면 회차를 끝난 것으로 적지 않습니다: 다음 회차가 이 구간부터 다시 보게(끝났다고 적으면 따라잡기가 건너뜀).
        if (failed > 0) log.error("ALERT reconcile run {} left {} attempts unchecked; window stays open", runId, failed)
        else runs.finishRun(runId, candidates.size, issues.values.sum(), issues.toString(), clock.instant())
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
            val record = { pgCancel.record("void:$id", id, p.paymentKey, balance, "주문 종료 뒤 확인된 승인 취소(망취소)") }
            tx.execute { orders.lock(orderId); record() } // 기록 커밋 → 다시 잠그고 보내기(PgCancelHandler 참고)
            tx.execute { orders.lock(orderId); pgCancel.send(record()) }
        }
        log.error("ALERT net-cancel {} {}원: order already closed when PG approval was found", id, balance)
    }
}
