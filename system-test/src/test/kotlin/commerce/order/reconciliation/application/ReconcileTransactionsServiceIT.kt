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
import commerce.order.reconciliation.domain.ReconIssue
import commerce.system.support.*
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId

/** 거래 대사: PG 누적 상태와 우리 장부를 한 건씩 맞춥니다. */
class ReconcileTransactionsServiceIT : AbstractIntegrationTest() {
    @Autowired lateinit var reconcileTransactions: ReconcileTransactionsService

    private fun reconcile() = reconcileTransactions(TestClock.instant().minus(Duration.ofHours(2)), TestClock.instant().plusSeconds(1))
    private fun items() = db.sql("SELECT issue FROM reconciliation_items ORDER BY id").query(String::class.java).list()

    @Test
    fun `승인과 부분 취소가 양쪽에 똑같으면 아무것도 기록하지 않는다`() {
        val o = orderOf(1, product(10_000) to 2)
        pay(o, 1)
        cancelOrder(o, 1, mapOf((units(o).first().itemId) to 1), "CUSTOMER")
        val s = reconcile()
        s.checked shouldBe 1
        s.issues shouldBe emptyMap()
        items() shouldBe emptyList()
    }

    @Test
    fun `우리가 포기한 주문에 PG 승인이 있으면 망취소하고 다시 돌려도 한 번만 취소한다`() {
        val o = orderOf(1, product(20_000) to 1)
        val prep = preparePayment(o, 1, null)
        widget(prep) // 결제창 인증까지 함
        TestClock.advance(Duration.ofMinutes(16))
        expireUnpaidOrders() // 우리는 만료로 끝냄(시도 CLOSED)
        pg.forceApprove(prep.attemptId!!) // 그런데 PG에서는 승인이 남(우리가 모르는 승인)

        reconcile().issues shouldBe mapOf(ReconIssue.NET_CANCEL to 1)
        pg.canceledAmount(prep.attemptId!!) shouldBe 20_000L
        reconcile() // 겹쳐 돌려도
        pg.canceledAmount(prep.attemptId!!) shouldBe 20_000L
        orderStatus(o) shouldBe "EXPIRED"
    }

    @Test
    fun `우리만 승인으로 기록한 결제는 사람 확인으로 남긴다`() {
        val o = orderOf(1, product(20_000) to 1)
        val prep = preparePayment(o, 1, null)
        // 장부 오류 흉내: PG 승인 없이 우리 시도만 APPROVED
        db.sql("UPDATE payment_attempts SET status = 'APPROVED', approved_at = ?, amount = 20000 WHERE id = ?").params(TestClock.instant().ts(), prep.attemptId!!).update()
        reconcile().issues shouldBe mapOf(ReconIssue.MISSING_AT_PG to 1)
        db.sql("SELECT action FROM reconciliation_items").query(String::class.java).single() shouldBe "사람 확인"
    }

    @Test
    fun `PG에서만 취소된 금액은 취소 누계 불일치로 잡는다`() {
        val o = orderOf(1, product(10_000) to 2)
        val r = pay(o, 1)
        pg.cancel(paymentKey(r.attemptId!!), "고객 요청", 10_000, "cancel:x") // PG 취소는 됐는데 우리 커밋이 실패한 상황
        reconcile().issues shouldBe mapOf(ReconIssue.CANCEL_MISMATCH to 1)
    }

    @Test
    fun `승인 시각 도입 전에 승인된 결제를 나중에 부분 취소해도 망취소하지 않는다`() {
        val o = orderOf(1, product(10_000) to 2)
        val r = pay(o, 1)
        db.sql("UPDATE payment_attempts SET approved_at = NULL WHERE id = ?").param(r.attemptId).update() // V5 이전 데이터 흉내
        cancelOrder(o, 1, mapOf((units(o).first().itemId) to 1), "CUSTOMER") // PG CANCEL 거래가 후보로 끌어옴
        reconcile().issues shouldBe emptyMap()
        pg.canceledAmount(r.attemptId!!) shouldBe 10_000L // 부분 취소한 만큼만
    }

    @Test
    fun `망취소한 결제는 다음 회차에 다시 경보하지 않는다`() {
        val o = orderOf(1, product(20_000) to 1)
        val prep = preparePayment(o, 1, null)
        widget(prep)
        TestClock.advance(Duration.ofMinutes(16))
        expireUnpaidOrders()
        pg.forceApprove(prep.attemptId!!)
        reconcile().issues shouldBe mapOf(ReconIssue.NET_CANCEL to 1)
        reconcile().issues shouldBe emptyMap()
        items().size shouldBe 1
    }

    @Test
    fun `일치하는 승인은 PG 거래 목록으로 확인하고 건마다 조회하지 않는다`() {
        repeat(3) { pay(orderOf(1, product(10_000) to 1), 1) }
        pg.lookups.set(0)
        reconcile().issues shouldBe emptyMap()
        pg.lookups.get() shouldBe 0
    }

    @Test
    fun `앞 회차가 밀려 오래전에 끝났으면 그 끝보다 2시간 앞부터 이어서 본다`() {
        val stale = TestClock.instant().minus(Duration.ofHours(5))
        db.sql("INSERT INTO reconciliation_runs(kind, window_from, window_to, started_at, finished_at) VALUES ('TRANSACTION', ?, ?, ?, ?)")
            .params(stale.minus(Duration.ofHours(2)).ts(), stale.ts(), stale.ts(), stale.ts()).update()
        reconcileTransactions()
        db.sql("SELECT window_from FROM reconciliation_runs ORDER BY id DESC LIMIT 1").query { rs, _ -> rs.getTimestamp(1).toInstant() }.single() shouldBe stale.minus(Duration.ofHours(2))
    }

    @Test
    fun `건별 조회가 실패한 회차는 끝난 것으로 적지 않아 다음 따라잡기가 다시 본다`() {
        val o = orderOf(1, product(10_000) to 1)
        val prep = preparePayment(o, 1, null)
        widget(prep)
        TestClock.advance(Duration.ofMinutes(16))
        expireUnpaidOrders()
        pg.forceApprove(prep.attemptId!!) // 조회가 필요한 건(PG 승인 + 우리는 포기)
        TestClock.advance(Duration.ofSeconds(1)) // 구간 끝은 제외라 승인 시각보다 뒤에서 돌림
        pg.lookupDown = true               // 거래 목록은 되고 건별 조회만 안 됨
        reconcileTransactions().checked shouldBe 1
        pg.lookupDown = false
        db.sql("SELECT COUNT(*) FROM reconciliation_runs WHERE finished_at IS NOT NULL").query(Int::class.java).single() shouldBe 0
    }

    @Test
    fun `밀리지 않았으면 최근 2시간을 본다`() {
        reconcileTransactions()
        db.sql("SELECT window_from FROM reconciliation_runs ORDER BY id DESC LIMIT 1").query { rs, _ -> rs.getTimestamp(1).toInstant() }.single() shouldBe
            TestClock.instant().minus(Duration.ofHours(2))
    }
}
