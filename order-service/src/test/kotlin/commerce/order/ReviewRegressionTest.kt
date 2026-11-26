package commerce.order

import commerce.order.FaultyCouponClient.Mode
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Duration

/** 독립 리뷰에서 찾은 부분 실패 경로. 고치기 전에는 깨졌던 것들입니다. */
class ReviewRegressionTest : IntegrationTest() {

    @Suppress("UNCHECKED_CAST")
    private fun units(o: Long) = orders.order(o)["units"] as List<Map<String, Any?>>

    @Test
    fun `부분 취소 커밋 실패 뒤 다른 묶음으로 재취소해도 같은 수량은 한 번만 환불`() {
        val o = orderOf(1, product(1_000) to 3)
        val attemptId = pay(o, 1).attemptId!!
        val first = units(o).last()
        // 1번 수량 환불은 PG에서 됐는데 우리 커밋이 실패한 상황
        pg.cancel(paymentKey(attemptId), "고객 요청", first["paid"] as Long, "cancel:${first["unitId"]}")

        cancels.cancel(o, 1, null, "CUSTOMER") shouldBe 3_000L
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
        val refunded = cancels.cancel(o, 1, mapOf(item to 1), "CUSTOMER")
        db.sql("UPDATE outbox SET payload = '{\"discountAmount\":1,\"seq\":2}' WHERE command = 'confirm'").update()
        TestClock.advance(Duration.ofMinutes(1))
        relayAll()
        orderStatus(o) shouldBe "HOLD"

        payments.cancelHeld()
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
}
