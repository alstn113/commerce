package commerce.order

import commerce.order.application.*
import commerce.order.domain.*
import commerce.order.infra.coupon.*
import commerce.order.infra.toss.*
import commerce.order.presentation.*
import commerce.order.infra.toss.FakeTossPayments.Fault
import commerce.order.FaultyCouponHttp.Mode
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Duration

/** 4~5단계: 결제 정상 흐름과 실패 경로. 테스트 이름 = 51 §6 위험 행. */
class PaymentFlowTest : IntegrationTest() {

    private fun stock(p: Long) = db.sql("SELECT stock FROM products WHERE id = ?").param(p).query(Int::class.java).single()

    @Test
    fun `정상 - 준비(예약) → 결제창 → confirm → PAID → outbox → 쿠폰 USED`() {
        val p = product(20_000)
        val c = issued(template(value = 3_000), 1)
        val o = orderOf(1, p to 1)

        val prep = preparePayment(o, 1, c)
        prep.amount shouldBe 17_000L
        couponStatus(c) shouldBe "RESERVED"
        orderStatus(o) shouldBe "PENDING" // 결제창에 있는 동안은 아직 PENDING

        confirmPayment(o, 1, prep.attemptId!!, widget(prep), 17_000).code shouldBe "PAID"
        couponStatus(c) shouldBe "RESERVED" // 확정은 outbox가 보냄
        relayAll()
        couponStatus(c) shouldBe "USED"
        usageStatus("${prep.attemptId}_$c") shouldBe "CONFIRMED"
    }

    @Test
    fun `결제창 금액 변조 - 저장한 금액과 다르면 PG를 부르지 않는다`() {
        val o = orderOf(1, product(20_000) to 1)
        val prep = preparePayment(o, 1, null)
        confirmPayment(o, 1, prep.attemptId!!, "pk", 100).code shouldBe "AMOUNT_TAMPERED"
        pg.confirmCalls.get() shouldBe 0
        orderStatus(o) shouldBe "PENDING"
    }

    @Test
    fun `successUrl 새로고침으로 confirm이 두 번 와도 PG 승인은 한 번`() {
        val o = orderOf(1, product(20_000) to 1)
        val prep = preparePayment(o, 1, null)
        val key = widget(prep)
        confirmPayment(o, 1, prep.attemptId!!, key, 20_000).code shouldBe "PAID"
        confirmPayment(o, 1, prep.attemptId!!, key, 20_000).code shouldBe "ATTEMPT_NOT_READY"
        pg.confirmCalls.get() shouldBe 1
    }

    @Test
    fun `카드 거절 뒤 다른 카드로 재결제 - 새 시도, 새 사용 건`() {
        val p = product(20_000)
        val c = issued(template(), 1)
        val o = orderOf(1, p to 1)
        pg.inject(Fault.DECLINE)

        val first = pay(o, 1, c)
        first.code shouldBe "CARD_DECLINED"
        orderStatus(o) shouldBe "PENDING"
        shouldThrow<ApiException> { preparePayment(o, 1, c) }.code shouldBe "ATTEMPT_IN_PROGRESS" // 이전 시도의 해제가 확정되기 전에는 새 시도 없음

        relayAll()
        couponStatus(c) shouldBe "ISSUED"
        val second = pay(o, 1, c)
        second.code shouldBe "PAID"
        relayAll()
        usageStatus("${first.attemptId}_$c") shouldBe "RELEASED"
        usageStatus("${second.attemptId}_$c") shouldBe "CONFIRMED"
        couponStatus(c) shouldBe "USED"
    }

    @Test
    fun `PG 결과 불명(승인됐는데 응답 유실) - 예약 유지, 만료 배치도 못 건드림, 대조로 PAID`() {
        val p = product(20_000)
        val c = issued(template(), 1)
        val o = orderOf(1, p to 1)
        pg.inject(Fault.TIMEOUT_AFTER_APPROVE)

        val r = pay(o, 1, c)
        r.code shouldBe "PAYMENT_UNKNOWN"
        attempts(o).single()["status"] shouldBe "UNKNOWN"
        couponStatus(c) shouldBe "RESERVED"

        TestClock.advance(Duration.ofMinutes(20)) // 결제 제한 15분 지남
        expireUnpaidOrders() shouldBe 0          // PAYING이라 0행
        orderStatus(o) shouldBe "PAYING"
        couponStatus(c) shouldBe "RESERVED"       // 결제 진행 중 예약 만료: 쿠폰 서비스는 스스로 풀지 않음

        reconcilePayments()
        orderStatus(o) shouldBe "PAID"
        relayAll()
        couponStatus(c) shouldBe "USED"
        pg.confirmCalls.get() shouldBe 1          // 조회로 끝남, 다시 승인 안 함
    }

    @Test
    fun `PG에 닿기 전에 끊김 - 대조가 같은 멱등키로 다시 승인`() {
        val o = orderOf(1, product(20_000) to 1)
        pg.inject(Fault.TIMEOUT_BEFORE)
        pay(o, 1).code shouldBe "PAYMENT_UNKNOWN"
        TestClock.advance(Duration.ofMinutes(2))
        reconcilePayments()
        orderStatus(o) shouldBe "PAID"
    }

    @Test
    fun `PG 결과를 끝내 모름(토스 장애) - 대사 담당자 인계, 쿠폰은 예약 상태로 남음`() {
        val c = issued(template(), 1)
        val o = orderOf(1, product(20_000) to 1)
        pg.inject(Fault.TIMEOUT_BEFORE)
        pay(o, 1, c).code shouldBe "PAYMENT_UNKNOWN"
        pg.down = true
        TestClock.advance(Duration.ofMinutes(2))
        reconcilePayments()
        attempts(o).single()["status"] shouldBe "UNKNOWN" // 아직 인계 전: 다음 회차에 다시 대조
        TestClock.advance(Duration.ofMinutes(30))
        reconcilePayments()
        attempts(o).single()["status"] shouldBe "MANUAL_REVIEW"
        couponStatus(c) shouldBe "RESERVED"
    }

    @Test
    fun `결제창 이탈 - 미결제 만료 배치가 해제, 재고 복구, 늦은 confirm은 PG를 부르지 않음`() {
        val p = product(20_000, stock = 1)
        val c = issued(template(), 1)
        val o = orderOf(1, p to 1)
        val prep = preparePayment(o, 1, c)
        TestClock.advance(Duration.ofMinutes(16))

        expireUnpaidOrders() shouldBe 1
        orderStatus(o) shouldBe "EXPIRED"
        stock(p) shouldBe 1
        relayAll()
        couponStatus(c) shouldBe "ISSUED"

        confirmPayment(o, 1, prep.attemptId!!, widget(prep), prep.amount!!).code shouldBe "ATTEMPT_NOT_READY"
        pg.confirmCalls.get() shouldBe 0
    }

    @Test
    fun `결제 시작과 만료의 경쟁 - 제한 시간이 지난 confirm은 PAYING 전이 0행, PG 호출 없음`() {
        val c = issued(template(), 1)
        val o = orderOf(1, product(20_000) to 1)
        val prep = preparePayment(o, 1, c)
        TestClock.advance(Duration.ofMinutes(16)) // 배치는 아직 안 돎

        confirmPayment(o, 1, prep.attemptId!!, widget(prep), prep.amount!!).code shouldBe "ORDER_EXPIRED"
        pg.confirmCalls.get() shouldBe 0
        expireUnpaidOrders() shouldBe 1
        relayAll()
        couponStatus(c) shouldBe "ISSUED"
    }

    @Test
    fun `예약 직후 만료 배치가 끼어듦 - 시도 하나에 해제는 한 번, 쿠폰은 풀림`() {
        val c = issued(template(), 1)
        val o = orderOf(1, product(20_000) to 1)
        couponFaults.afterReserve = {
            TestClock.advance(Duration.ofMinutes(16))
            expireUnpaidOrders()
        }
        preparePayment(o, 1, c).code shouldBe "ORDER_EXPIRED"
        outboxRows().map { it.first } shouldBe listOf("release")
        relayAll()
        couponStatus(c) shouldBe "ISSUED"
        attempts(o).single()["status"] shouldBe "CLOSED"
    }

    @Test
    fun `쿠폰 서비스 장애 중 결제 - 예약 없이 PG로 가지 않음, 해제 확인 뒤 쿠폰 없이 결제 가능`() {
        val c = issued(template(), 1)
        val o = orderOf(1, product(20_000) to 1)
        couponFaults.fail("/reserve", Mode.FAIL_BEFORE)
        preparePayment(o, 1, c).code shouldBe "COUPON_UNAVAILABLE"
        pg.confirmCalls.get() shouldBe 0
        relayAll()
        pay(o, 1).code shouldBe "PAID"
    }

    @Test
    fun `예약 응답 유실 - 같은 usageId로 해제를 보내 쿠폰이 묶이지 않음`() {
        val c = issued(template(), 1)
        val o = orderOf(1, product(20_000) to 1)
        couponFaults.fail("/reserve", Mode.LOSE_RESPONSE) // 쿠폰 서비스는 예약했는데 주문 서비스는 모름
        preparePayment(o, 1, c).code shouldBe "COUPON_UNAVAILABLE"
        couponStatus(c) shouldBe "RESERVED"
        relayAll()
        couponStatus(c) shouldBe "ISSUED"
    }

    @Test
    fun `해제된 시도의 늦은 reserve - 묘비 때문에 409, 쿠폰 다시 안 잠금`() {
        val c = issued(template(), 1)
        val o = orderOf(1, product(20_000) to 1)
        couponFaults.fail("/reserve", Mode.FAIL_BEFORE) // 예약 요청이 길 위에서 늦어지는 상황
        val r = preparePayment(o, 1, c)
        relayAll() // 해제가 먼저 도착 → 묘비
        usageStatus("${r.attemptId}_$c") shouldBe "RELEASED"

        val late = coupon.post(
            "/internal/coupons/$c/reserve",
            mapOf("orderId" to o, "paymentAttemptId" to r.attemptId, "userId" to 1, "finalOrderAmount" to 20_000),
        )
        late.status shouldBe 409
        late.body["code"] shouldBe "USAGE_CLOSED"
        couponStatus(c) shouldBe "ISSUED"
    }
}
