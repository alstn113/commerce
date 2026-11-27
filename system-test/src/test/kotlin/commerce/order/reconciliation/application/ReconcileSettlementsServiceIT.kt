package commerce.order.reconciliation.application

import commerce.order.application.dto.*
import commerce.order.application.exception.*
import commerce.order.application.port.*
import commerce.order.cancel.application.dto.*
import commerce.order.cancel.application.exception.*
import commerce.order.cancel.application.port.*
import commerce.order.cart.application.dto.*
import commerce.order.cart.application.port.*
import commerce.order.common.application.exception.*
import commerce.order.common.application.port.*
import commerce.order.order.application.dto.*
import commerce.order.order.application.exception.*
import commerce.order.order.application.port.*
import commerce.order.outbox.application.dto.*
import commerce.order.outbox.application.port.*
import commerce.order.payment.application.dto.*
import commerce.order.payment.application.exception.*
import commerce.order.payment.application.port.*
import commerce.order.payment.infra.toss.FakeTossPayments.Fault
import commerce.order.product.application.port.*
import commerce.order.reconciliation.application.dto.*
import commerce.order.reconciliation.application.port.*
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
        cancelOrder(o, 1, mapOf((units(o).first().itemId) to 1), "CUSTOMER")
        TestClock.advance(Duration.ofDays(1))
        val s = reconcileSettlements(day).single()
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
        reconcileSettlements(day).single().mismatched shouldBe 1
        db.sql("SELECT issue FROM reconciliation_items").query(String::class.java).single() shouldBe "SETTLEMENT_MISMATCH"
    }

    @Test
    fun `최근 31일 중 끝나지 않은 날을 모두 보고 다음 실행은 남은 날이 없다`() {
        reconcileSettlements(today.minusDays(4)) // 4일 전은 이미 끝남
        reconcileSettlements().size shouldBe 30 // 어제까지 31일 중 나머지 30일
        reconcileSettlements() shouldBe emptyList()
    }

    @Test
    fun `PG 정산이 아직 준비되지 않은 날은 완료로 적지 않아 다음 실행이 다시 본다`() {
        val o = orderOf(1, product(10_000) to 1)
        pay(o, 1) // 오늘 승인: PG 정산은 내일부터 조회됨
        val s = reconcileSettlements(today).single()
        s.finished shouldBe false
        db.sql("SELECT COUNT(*) FROM reconciliation_runs WHERE kind = 'SETTLEMENT'").query(Int::class.java).single() shouldBe 0 // 미준비면 회차 기록도 안 남김
        TestClock.advance(Duration.ofDays(1))
        reconcileSettlements().single { it.checked > 0 }.finished shouldBe true // 다음 날 인자 없는 자동 실행이 그날을 집음(나머지 30일은 빈 날)
    }

    @Test
    fun `같은 날 전액 환불한 날도 당일에는 완료로 적지 않고 다음 날 자동 실행이 대사한다`() {
        val o = orderOf(1, product(10_000) to 1)
        pay(o, 1)
        cancelOrder(o, 1, null, "CUSTOMER")
        reconcileSettlements(today).single().finished shouldBe false // 오늘은 PG 정산 전
        db.sql("SELECT COUNT(*) FROM reconciliation_runs WHERE kind = 'SETTLEMENT'").query(Int::class.java).single() shouldBe 0
        TestClock.advance(Duration.ofDays(1))
        val s = reconcileSettlements().single { it.checked > 0 }
        s.finished shouldBe true
        s.mismatched shouldBe 0
    }
}
