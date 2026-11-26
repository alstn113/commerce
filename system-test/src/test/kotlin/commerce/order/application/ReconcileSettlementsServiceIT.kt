package commerce.order.application

import commerce.order.infra.toss.FakeTossPayments.Fault
import commerce.system.support.*
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId

/** 정산 대사: 정산일의 PG 정산 줄과 그날 우리 순매출(승인 − 취소)을 비교합니다. 정산은 다음 날부터 조회됩니다. */
class ReconcileSettlementsServiceIT : AbstractIntegrationTest() {
    @Autowired lateinit var reconcileSettlements: ReconcileSettlementsService

    private val today get() = LocalDate.ofInstant(TestClock.instant(), ZoneId.of("Asia/Seoul"))

    @Test
    fun `어제 승인과 부분 취소는 정산 순매출과 같고 지급액은 금액에서 수수료를 뺀 값이다`() {
        val day = today
        val o = orderOf(1, product(10_000) to 2)
        pay(o, 1)
        cancelOrder(o, 1, mapOf((units(o).first()["itemId"] as Long) to 1), "CUSTOMER")
        TestClock.advance(Duration.ofDays(1))
        val s = reconcileSettlements(day)!!
        s.mismatched shouldBe 0
        s.amount shouldBe 10_000L // 20,000 승인 − 10,000 취소
        s.payOut shouldBe s.amount - s.fees
    }

    @Test
    fun `PG에서만 취소된 날은 정산이 우리 순매출과 달라 불일치로 남긴다`() {
        val day = today
        val o = orderOf(1, product(10_000) to 2)
        val r = pay(o, 1)
        pg.cancel(paymentKey(r.attemptId!!), "고객 요청", 10_000, "cancel:x")
        TestClock.advance(Duration.ofDays(1))
        reconcileSettlements(day)!!.mismatched shouldBe 1
        db.sql("SELECT issue FROM reconciliation_items").query(String::class.java).single() shouldBe "SETTLEMENT_MISMATCH"
    }

    @Test
    fun `놓친 정산일이 있으면 마지막으로 끝난 날 다음부터 어제까지 하루씩 따라잡는다`() {
        reconcileSettlements(today.minusDays(4)) // 4일 전까지는 했고, 3·2·1일 전을 놓침
        val done = generateSequence { reconcileSettlements() }.map { it.runId }.toList()
        done.size shouldBe 3
        reconcileSettlements() shouldBe null // 어제까지 끝남
    }

    @Test
    fun `오래 멈춰 있었어도 건너뛰는 날 없이 가장 오래된 빈 날부터 따라잡는다`() {
        val yesterday = LocalDate.ofInstant(TestClock.instant(), ZoneId.of("Asia/Seoul")).minusDays(1)
        reconcileSettlements(yesterday.minusDays(40))
        val first = reconcileSettlements()!!
        db.sql("SELECT window_from FROM reconciliation_runs WHERE id = ?").param(first.runId).query { rs, _ -> rs.getTimestamp(1).toInstant() }.single() shouldBe
            yesterday.minusDays(39).atStartOfDay(ZoneId.of("Asia/Seoul")).toInstant()
        generateSequence { reconcileSettlements() }.count() shouldBe 39 // 남은 날 전부(배치는 한 번에 31일까지만 돎)
    }
}
