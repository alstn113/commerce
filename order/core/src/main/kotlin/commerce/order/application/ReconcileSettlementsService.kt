package commerce.order.application

import commerce.order.domain.ReconIssue
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId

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

    /**
     * @param soldDate null이면 "다음 차례 하루": 마지막으로 끝난 정산일 다음 날(없으면 어제). 어제까지 다 했으면 null.
     *   07시 실행을 놓친 날이 있어도 다음 실행이 밀린 날부터 하루씩 따라잡습니다. 건너뛰는 날은 없고, 한 번에 최대 31일씩(더 밀렸으면 경보).
     */
    operator fun invoke(soldDate: LocalDate? = null): Summary? {
        if (soldDate != null) return run(soldDate)
        val yesterday = LocalDate.ofInstant(clock.instant(), zone).minusDays(1)
        val next = runs.lastFinishedTo(KIND)?.let { LocalDate.ofInstant(it, zone) } ?: yesterday
        if (next.isAfter(yesterday)) return null
        // 가장 오래된 빈 날부터 하루씩. 건너뛰지 않으므로 오래 멈췄어도 잃는 날은 없고, 한 번에 처리할 일수는 부르는 쪽(Jobs)이 제한합니다.
        if (next.isBefore(yesterday.minusDays(MAX_CATCH_UP_DAYS - 1)))
            log.error("ALERT settlement reconcile is behind since {} ({} days); catching up {} days per run", next, java.time.temporal.ChronoUnit.DAYS.between(next, yesterday) + 1, MAX_CATCH_UP_DAYS)
        return run(next)
    }

    private fun run(soldDate: LocalDate): Summary {
        val from = soldDate.atStartOfDay(zone).toInstant()
        val to = soldDate.plusDays(1).atStartOfDay(zone).toInstant()
        val runId = runs.startRun(KIND, from, to, clock.instant())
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

    companion object {
        const val KIND = "SETTLEMENT"
        const val MAX_CATCH_UP_DAYS = 31L
    }
}
