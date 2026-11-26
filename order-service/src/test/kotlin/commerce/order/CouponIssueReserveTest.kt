package commerce.order

import commerce.order.application.*
import commerce.order.domain.*
import commerce.order.infra.coupon.*
import commerce.order.infra.toss.*
import commerce.order.presentation.*
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors

class CouponIssueReserveTest : IntegrationTest() {

    private fun <T> concurrently(n: Int, task: (Int) -> T): List<T> {
        val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(n)
        val fs = (0 until n).map { i -> pool.submit<T> { start.await(); task(i) } }
        start.countDown()
        return fs.map { it.get() }.also { pool.shutdown() }
    }

    @Test
    fun `선착순 발급 - 마지막 한 장에 10명이 몰리면 한 장만`() {
        val t = template(maxIssue = 1)
        val codes = concurrently(10) { i -> issue(t, 100L + i).let { if (it.ok) "OK" else it.body["code"] } }
        codes shouldContainExactlyInAnyOrder listOf("OK") + List(9) { "SOLD_OUT" }
        Env.couponDb.sql("SELECT COUNT(*) FROM user_coupons").query(Int::class.java).single() shouldBe 1
    }

    @Test
    fun `1인 1장 - 같은 사람이 동시에 10번 눌러도 한 장, 나머지는 기존 쿠폰 ID`() {
        val t = template()
        val res = concurrently(10) { issue(t, 1) }
        res.count { it.ok } shouldBe 1
        val id = res.first { it.ok }.body["userCouponId"]
        res.filter { !it.ok }.map { it.body["userCouponId"] }.toSet() shouldBe setOf(id)
    }

    @Test
    fun `예약은 최종 금액으로 조건을 검증하고 할인액을 고정한다`() {
        val p = product(9_000)
        val c = issued(template(min = 10_000), 1)
        val o = orderOf(1, p to 1)
        preparePayment(o, 1, c).code shouldBe "MIN_ORDER_AMOUNT_NOT_MET"
        couponStatus(c) shouldBe "ISSUED"
        attempts(o).single()["status"] shouldBe "CLOSED" // 예약 안 된 시도는 바로 닫혀서 쿠폰 없이 다시 결제 가능
        pay(o, 1).code shouldBe "PAID"
    }

    @Test
    fun `정률 쿠폰은 최대 할인 금액에서 멈춘다`() {
        val p = product(100_000)
        val c = issued(template(type = "RATE", value = 10, maxDiscount = 5_000), 1)
        val o = orderOf(1, p to 1)
        preparePayment(o, 1, c).amount shouldBe 95_000L
    }

    @Test
    fun `만료된 쿠폰은 예약되지 않는다`() {
        val p = product(20_000)
        val c = issued(template(validDays = 1), 1)
        TestClock.advance(Duration.ofDays(2))
        val o = orderOf(1, p to 1)
        preparePayment(o, 1, c).code shouldBe "COUPON_EXPIRED"
    }

    @Test
    fun `같은 쿠폰을 두 주문이 동시에 예약하면 하나만 성공`() {
        val p = product(20_000)
        val c = issued(template(), 1)
        val o1 = orderOf(1, p to 1)
        val o2 = orderOf(1, p to 1)
        val codes = concurrently(2) { i -> preparePayment(if (i == 0) o1 else o2, 1, c).code }
        codes shouldContainExactlyInAnyOrder listOf("READY", "COUPON_HELD")
        couponStatus(c) shouldBe "RESERVED"
    }

    @Test
    fun `같은 명령 재전송은 저장된 응답, 같은 순번 다른 본문은 422`() {
        val c = issued(template(), 1)
        val body = mapOf("orderId" to 1, "paymentAttemptId" to "a1", "userId" to 1, "finalOrderAmount" to 20_000)
        val first = coupon.post("/internal/coupons/$c/reserve", body)
        val again = coupon.post("/internal/coupons/$c/reserve", body)
        again.status shouldBe 200
        again.body["discountAmount"] shouldBe first.body["discountAmount"]
        again.body["replayed"] shouldBe true
        coupon.post("/internal/coupons/$c/reserve", body + ("finalOrderAmount" to 30_000)).body["code"] shouldBe "IDEMPOTENCY_MISMATCH"

        val usage = first.body["usageId"]
        coupon.post("/internal/usages/$usage/confirm", mapOf("discountAmount" to 3000, "seq" to 2)).status shouldBe 200
        coupon.post("/internal/usages/$usage/confirm", mapOf("discountAmount" to 3000, "seq" to 2)).body["replayed"] shouldBe true
        couponStatus(c) shouldBe "USED"
    }

    @Test
    fun `묘비는 규칙대로 쓴 usageId만 받는다 - a_01은 400`() {
        val c = issued(template(), 1)
        coupon.post("/internal/usages/a_0$c/release", mapOf("reason" to "PAYMENT_FAILED", "seq" to 3)).status shouldBe 400
        coupon.post("/internal/usages/a_$c/release", mapOf("reason" to "PAYMENT_FAILED", "seq" to 3)).body["tombstone"] shouldBe true
    }
}
