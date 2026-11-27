package commerce.order.payment.application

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
import commerce.order.reconciliation.application.ReconcileTransactionsService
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

/** 카드사 타임아웃: 토스가 500 FAILED_CARD_COMPANY_RESPONSE를 주고, 카드사 결론은 나중에 납니다. */
class CardCompanyTimeoutIT : AbstractIntegrationTest() {
    @Autowired lateinit var reconcileTransactions: ReconcileTransactionsService

    @Test
    fun `카드사 응답이 늦으면 결과 불명으로 쿠폰·재고를 쥐고 카드사가 승인하면 대조가 결제 완료로 맞춘다`() {
        val p = product(20_000, stock = 1)
        val c = issued(template(), 1)
        val o = orderOf(1, p to 1)
        pg.inject(Fault.CARD_COMPANY_TIMEOUT)
        val r = pay(o, 1, c)
        r.code shouldBe "PAYMENT_UNKNOWN"
        couponStatus(c) shouldBe "RESERVED"
        stock(p) shouldBe 0

        TestClock.advance(Duration.ofMinutes(2))
        reconcilePayments() // 같은 키 재요청은 첫 응답(500) 그대로 → 아직 결과 불명
        orderStatus(o) shouldBe "PAYING"

        pg.resolveCardCompany(r.attemptId!!, approved = true)
        TestClock.advance(Duration.ofMinutes(2))
        reconcilePayments()
        orderStatus(o) shouldBe "PAID"
        relayAll()
        couponStatus(c) shouldBe "USED"
    }

    @Test
    fun `카드사가 결국 실패하면 최종 실패로 보고 쿠폰을 푼다`() {
        val c = issued(template(), 1)
        val o = orderOf(1, product(20_000) to 1)
        pg.inject(Fault.CARD_COMPANY_TIMEOUT)
        val r = pay(o, 1, c)
        pg.resolveCardCompany(r.attemptId!!, approved = false)
        TestClock.advance(Duration.ofMinutes(2))
        reconcilePayments()
        orderStatus(o) shouldBe "PENDING" // 거절과 같은 갈래: 기한 안이면 다시 결제 가능
        relayAll()
        couponStatus(c) shouldBe "ISSUED"
    }

    @Test
    fun `카드사 결론이 30분 넘게 안 나면 사람에게 넘기고 나중에 승인이 나면 거래 대사가 반영한다`() {
        val c = issued(template(), 1)
        val o = orderOf(1, product(20_000) to 1)
        pg.inject(Fault.CARD_COMPANY_TIMEOUT)
        val r = pay(o, 1, c)
        TestClock.advance(Duration.ofMinutes(31))
        reconcilePayments()
        attempts(o).single().status shouldBe "MANUAL_REVIEW" // 인증 10분이 지났어도 카드사 대기 중이라 만료로 보지 않음
        couponStatus(c) shouldBe "RESERVED"

        pg.resolveCardCompany(r.attemptId!!, approved = true)
        val s = reconcileTransactions(TestClock.instant().minus(Duration.ofHours(2)), TestClock.instant().plusSeconds(1))
        s.issues shouldBe mapOf(ReconIssue.APPLY_APPROVAL to 1)
        orderStatus(o) shouldBe "PAID"
    }

    @Test
    fun `카드사가 거절하면 바로 실패로 보고 쿠폰을 푼다`() {
        val c = issued(template(), 1)
        val o = orderOf(1, product(20_000) to 1)
        pg.inject(Fault.CARD_COMPANY_REJECT)
        pay(o, 1, c).code shouldBe "CARD_DECLINED"
        relayAll()
        couponStatus(c) shouldBe "ISSUED"
    }
}
