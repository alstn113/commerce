package commerce.order.order.presentation

import commerce.system.support.AbstractApiTest
import commerce.system.support.TestClock
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Duration

/** 주문 컨트롤러 API를 하나씩 HTTP로. */
class OrderControllerApiTest : AbstractApiTest() {

    @Test
    fun `빈 장바구니로 주문하면 400과 CART_EMPTY를 준다`() {
        val r = orderApi.asUser(1).post("/orders")
        r.status shouldBe 400
        r.map["code"] shouldBe "CART_EMPTY"
    }

    @Test
    fun `남의 주문은 결제를 준비할 수 없다`() {
        val o = orderOf(1, product(10_000) to 1)
        val r = orderApi.asUser(2).post("/orders/$o/payments/prepare", mapOf<String, Any?>())
        r.status shouldBe 404
    }

    @Test
    fun `결제창이 돌려준 금액이 준비한 금액과 다르면 400과 AMOUNT_TAMPERED를 준다`() {
        val o = orderOf(1, product(10_000) to 1)
        val prep = orderApi.asUser(1).post("/orders/$o/payments/prepare", mapOf<String, Any?>()).map
        val r = orderApi.asUser(1).post("/orders/$o/payments/confirm",
            mapOf("paymentKey" to "pk", "paymentAttemptId" to prep["attemptId"], "amount" to 100))
        r.status shouldBe 400
        r.map["code"] shouldBe "AMOUNT_TAMPERED"
        pg.confirmCalls.get() shouldBe 0
    }

    @Test
    fun `사용자 헤더가 없으면 400을 준다`() {
        orderApi.post("/orders").status shouldBe 400
    }

    @Test
    fun `남의 주문은 조회도 취소도 할 수 없다`() {
        val (o, _) = paidOrder(null, product(10_000) to 1)
        orderApi.asUser(1).get("/orders/$o").status shouldBe 200
        orderApi.asUser(2).get("/orders/$o").status shouldBe 404
        orderApi.asUser(2).post("/orders/$o/cancel", mapOf<String, Any?>()).status shouldBe 409
        orderStatus(o) shouldBe "PAID"
    }

    @Test
    fun `고객이 본문에 판매자 귀책을 넣어도 고객 귀책으로 취소해 보상 쿠폰을 주지 않는다`() {
        val c = issued(template(validDays = 1), 1)
        val (o, _) = paidOrder(c, product(20_000) to 1)
        TestClock.advance(Duration.ofDays(2))
        orderApi.asUser(1).post("/orders/$o/cancel", mapOf("fault" to "SELLER")).status shouldBe 200
        relayAll()
        getOrder(o).couponResult shouldBe "NOT_RESTORED"
    }
}
