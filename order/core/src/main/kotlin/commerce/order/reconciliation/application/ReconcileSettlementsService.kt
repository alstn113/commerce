package commerce.order.reconciliation.application

import commerce.order.payment.application.port.PaymentAttemptRepository
import commerce.order.payment.application.port.PaymentGatewayPort
import commerce.order.reconciliation.application.dto.ReconItem
import commerce.order.reconciliation.application.port.ReconciliationRepository
import commerce.order.reconciliation.domain.ReconIssue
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

    /** @param finished false면 PG 정산이 아직 준비되지 않아 완료로 적지 않음(다음 실행이 다시 봄) */
    data class Summary(val runId: Long, val checked: Int, val mismatched: Int, val amount: Long, val fees: Long, val payOut: Long, val finished: Boolean = true)

    /**
     * @param soldDate null이면 최근 31일(어제까지) 중 **끝나지 않은 날 전부**를 오래된 날부터 하루씩 봅니다.
     *   한 날이 실패해도 다음 날은 진행하고, 실패·미준비 날은 끝난 것으로 적지 않아 다음 실행이 다시 봅니다.
     *   31일보다 오래된 빈 날은 자동으로 보지 않습니다(날짜를 넘겨 명시 실행).
 *   shortcut: 명시 실행은 서비스 호출뿐(운영 API 없음). 운영이라면 인증된 관리자 도구에 둡니다.
     */
    operator fun invoke(soldDate: LocalDate? = null): List<Summary> {
        if (soldDate != null) return listOf(run(soldDate))
        val yesterday = LocalDate.ofInstant(clock.instant(), zone).minusDays(1)
        val oldest = yesterday.minusDays(MAX_CATCH_UP_DAYS - 1)
        val done = runs.finishedWindowsFrom(KIND, oldest.atStartOfDay(zone).toInstant()).map { LocalDate.ofInstant(it, zone) }.toSet()
        return generateSequence(oldest) { it.plusDays(1) }.takeWhile { !it.isAfter(yesterday) }.filter { it !in done }
            .mapNotNull { day -> runCatching { run(day) }.onFailure { log.error("ALERT settlement reconcile {} failed, will retry next run", day, it) }.getOrNull() }
            .toList()
    }

    private fun run(soldDate: LocalDate): Summary {
        val from = soldDate.atStartOfDay(zone).toInstant()
        val to = soldDate.plusDays(1).atStartOfDay(zone).toInstant()
        if (!soldDate.isBefore(LocalDate.ofInstant(clock.instant(), zone))) {
            // 토스 정산은 거래 다음 날부터 조회됩니다. 오늘 이후 날짜는 대사하지 않고 미완료로 둡니다(빈 목록을 "확정된 0"으로 착각하지 않게).
            return Summary(0, 0, 0, 0, 0, 0, finished = false)
        }
        val rows = pg.settlements(soldDate)
        val ourIds = attempts.approvedBetween(from, to) + attempts.canceledBetween(from, to)
        if (rows.isEmpty() && ourIds.any { attempts.netBetween(it, from, to) != 0L }) {
            // 우리 순매출은 있는데 PG 정산이 비어 있음 = 아직 준비 전. 회차를 만들지 않아 다음 실행이 다시 봅니다
            // (같은 날 전액 환불돼 순매출 0이면 PG 빈 목록이 맞으므로 완료로 진행).
            log.warn("settlement {} not ready at PG ({} of our attempts), will retry", soldDate, ourIds.size)
            return Summary(0, 0, 0, 0, 0, 0, finished = false)
        }
        val runId = runs.startRun(KIND, from, to, clock.instant())
        var mismatched = 0
        rows.filter { it.payOut != it.amount - it.fees }.forEach {
            mismatched++
            runs.addItem(runId, ReconItem(it.attemptId, ReconIssue.PAYOUT_INCONSISTENT, "-", it.toString(), "사람 확인"), clock.instant())
        }
        val pgNet = rows.groupBy { it.attemptId }.mapValues { (_, v) -> v.sumOf { it.amount } }
        val ids = (pgNet.keys + ourIds).toSortedSet()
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
