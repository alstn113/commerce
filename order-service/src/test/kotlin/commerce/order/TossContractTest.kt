package commerce.order

import commerce.order.application.*
import commerce.order.domain.*
import commerce.order.infra.coupon.*
import commerce.order.infra.toss.*
import commerce.order.presentation.*
import commerce.order.infra.toss.FakeTossPayments.Fault
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.time.Duration

/** 토스 계약(문서 59 §6)에서 오는 결과 해석. */
class TossContractTest : IntegrationTest() {
    @Autowired lateinit var api: TossWebhookController

    @Test
    fun `인증 10분이 지나도록 승인이 안 닿음 - 대조에서 EXPIRED, 최종 실패로 쿠폰 해제`() {
        val c = issued(template(), 1)
        val o = orderOf(1, product(20_000) to 1)
        pg.inject(Fault.TIMEOUT_BEFORE)
        pay(o, 1, c).code shouldBe "PAYMENT_UNKNOWN"
        TestClock.advance(Duration.ofMinutes(11))
        reconcilePayments()
        orderStatus(o) shouldBe "PENDING" // 거절과 같은 갈래: 마감 전이면 다시 결제 가능
        relayAll()
        couponStatus(c) shouldBe "ISSUED"
    }

    @Test
    fun `409 IDEMPOTENT_REQUEST_PROCESSING은 결과 불명 - 같은 키로 다시 보내 승인`() {
        val o = orderOf(1, product(20_000) to 1)
        pg.inject(Fault.PROCESSING)
        pay(o, 1).code shouldBe "PAYMENT_UNKNOWN"
        TestClock.advance(Duration.ofMinutes(2))
        reconcilePayments()
        orderStatus(o) shouldBe "PAID"
    }

    @Test
    fun `PROVIDER_ERROR(일시 오류)는 결과 불명 - 카드 거절로 오해해 쿠폰을 풀지 않음`() {
        val c = issued(template(), 1)
        val o = orderOf(1, product(20_000) to 1)
        pg.inject(Fault.PROVIDER_ERROR)
        pay(o, 1, c).code shouldBe "PAYMENT_UNKNOWN"
        couponStatus(c) shouldBe "RESERVED"
        TestClock.advance(Duration.ofMinutes(2))
        reconcilePayments()
        relayAll()
        couponStatus(c) shouldBe "USED"
    }

    @Test
    fun `웹훅은 조회로 재확인, 7번 재전송돼도 확정은 한 번`() {
        val c = issued(template(), 1)
        val o = orderOf(1, product(20_000) to 1)
        pg.inject(Fault.TIMEOUT_AFTER_APPROVE)
        val r = pay(o, 1, c)
        // 본문의 status는 믿지 않음: 위조된 ABORTED가 와도 조회 결과(DONE)를 따름
        val hook = mapOf("eventType" to "PAYMENT_STATUS_CHANGED", "data" to mapOf("orderId" to r.attemptId, "status" to "ABORTED"))
        repeat(7) { api.tossWebhook(hook) }
        orderStatus(o) shouldBe "PAID"
        outboxRows().count { it.first == "confirm" } shouldBe 1
        relayAll()
        couponStatus(c) shouldBe "USED"
    }

    @Test
    fun `부분 취소는 cancelAmount로, 마지막에 토스 상태가 CANCELED`() {
        val o = orderOf(1, product(1_000) to 2)
        val r = pay(o, 1)
        @Suppress("UNCHECKED_CAST")
        val item = (getOrder(o)["units"] as List<Map<String, Any?>>).first()["itemId"] as Long
        cancelOrder(o, 1, mapOf(item to 1), "CUSTOMER")
        pg.getByOrderId(r.attemptId!!)!!.status shouldBe "PARTIAL_CANCELED"
        cancelOrder(o, 1, null, "CUSTOMER")
        pg.getByOrderId(r.attemptId!!)!!.let { it.status shouldBe "CANCELED"; it.balanceAmount shouldBe 0L }
    }
}
