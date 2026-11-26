package commerce.order

import commerce.order.application.*
import commerce.order.domain.*
import commerce.order.infra.coupon.*
import commerce.order.infra.toss.*
import commerce.order.presentation.*
import commerce.order.FaultyCouponHttp.Mode
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Duration

/** 독립 리뷰에서 찾은 부분 실패 경로. 고치기 전에는 깨졌던 것들입니다. */
class ReviewRegressionTest : IntegrationTest() {

    @Suppress("UNCHECKED_CAST")
    private fun units(o: Long) = getOrder(o)["units"] as List<Map<String, Any?>>

    @Test
    fun `부분 취소 커밋 실패 뒤 다른 묶음으로 재취소해도 같은 수량은 한 번만 환불`() {
        val o = orderOf(1, product(1_000) to 3)
        val attemptId = pay(o, 1).attemptId!!
        val first = units(o).last()
        // 1번 수량 환불은 PG에서 됐는데 우리 커밋이 실패한 상황
        pg.cancel(paymentKey(attemptId), "고객 요청", first["paid"] as Long, "cancel:${first["unitId"]}")

        cancelOrder(o, 1, null, "CUSTOMER") shouldBe 3_000L
        pg.canceledAmount(attemptId) shouldBe 3_000L // 4,000이 아님
    }

    @Test
    fun `확정 재시도 중 부분 취소된 주문이 HOLD가 되면 남은 금액만 승인 취소`() {
        val c = issued(template(value = 3_000), 1)
        val o = orderOf(1, product(10_000) to 2)
        couponFaults.fail("/confirm", Mode.FAIL_BEFORE)
        val r = pay(o, 1, c)
        relayAll() // confirm 일시 실패
        val item = units(o).first()["itemId"] as Long
        val refunded = cancelOrder(o, 1, mapOf(item to 1), "CUSTOMER")
        db.sql("UPDATE outbox SET payload = '{\"discountAmount\":1,\"seq\":2}' WHERE command = 'confirm'").update()
        TestClock.advance(Duration.ofMinutes(1))
        relayAll()
        orderStatus(o) shouldBe "HOLD"

        cancelHeldOrders()
        orderStatus(o) shouldBe "CANCELED"
        pg.canceledAmount(r.attemptId!!) shouldBe 17_000L
        refunded shouldBe 8_500L
    }

    @Test
    fun `릴레이 중 예상 밖 예외 - 그 행만 미루고 다음 행은 나간다`() {
        val c1 = issued(template(), 1)
        val c2 = issued(template(), 2)
        val o1 = orderOf(1, product(20_000) to 1)
        val o2 = orderOf(2, product(20_000) to 1)
        pay(o1, 1, c1)
        pay(o2, 2, c2)
        couponFaults.fail("/confirm", Mode.CRASH)
        relayAll()
        couponStatus(c1) shouldBe "RESERVED"
        couponStatus(c2) shouldBe "USED"
        TestClock.advance(Duration.ofMinutes(1))
        relayAll()
        couponStatus(c1) shouldBe "USED"
    }

    @Test
    fun `해제가 거절되면 시도가 RELEASING에 갇히지 않고 MANUAL_REVIEW로 보인다`() {
        val c = issued(template(), 1)
        val o = orderOf(1, product(20_000) to 1)
        val r = pay(o, 1, c)
        relayAll() // CONFIRMED
        val usageId = "${r.attemptId}_$c"
        // 주문 서비스 버그 흉내: 확정된 사용 건에 해제를 보냄 → 쿠폰 서비스 409
        db.sql("UPDATE payment_attempts SET status = 'RELEASING' WHERE id = ?").param(r.attemptId).update()
        db.sql(
            """INSERT INTO outbox(order_id, command, usage_id, payload, status, next_attempt_at, created_at)
               VALUES (?, 'release', ?, '{"reason":"PAYMENT_FAILED","seq":3}', 'PENDING', ?, ?)""",
        ).params(o, usageId, TestClock.instant().ts(), TestClock.instant().ts()).update()
        relayAll()
        attempts(o).single()["status"] shouldBe "MANUAL_REVIEW"
        couponStatus(c) shouldBe "USED"
    }

    @Test
    fun `릴레이가 보내다 죽음 - 임대 기한이 지나면 다른 작업자가 다시 보낸다`() {
        val c = issued(template(), 1)
        val o = orderOf(1, product(20_000) to 1)
        pay(o, 1, c)
        // 작업자가 행을 집고(SENDING) 결과를 쓰기 전에 죽은 상태
        db.sql("UPDATE outbox SET status = 'SENDING', lease_token = 'dead', lease_until = ? WHERE command = 'confirm'")
            .param(TestClock.instant().plusSeconds(30).ts()).update()
        relayAll()
        couponStatus(c) shouldBe "RESERVED" // 기한 전에는 아무도 안 집음
        TestClock.advance(Duration.ofSeconds(31))
        relayAll()
        couponStatus(c) shouldBe "USED"
        outboxRows().single().second shouldBe "DONE"
    }

    @Test
    fun `임대를 빼앗긴 늦은 작업자의 결과는 버린다`() {
        val c = issued(template(), 1)
        val o = orderOf(1, product(20_000) to 1)
        pay(o, 1, c)
        // 작업자 A가 보내기 직전에 멈춤 → 임대 만료 → 작업자 B가 집어서 끝냄 → A가 깨어나 보내고 기록하려 함
        couponFaults.beforeOnce = "/confirm" to {
            TestClock.advance(Duration.ofSeconds(31))
            relayCouponCommands() shouldBe 1 // B
        }
        relayCouponCommands() // A
        val row = outboxRows().single()
        row.second shouldBe "DONE"
        row.third shouldBe 1 // B의 기록만 반영됨
        couponStatus(c) shouldBe "USED"
    }
}
