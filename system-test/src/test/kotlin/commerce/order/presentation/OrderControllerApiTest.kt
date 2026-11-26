package commerce.order.presentation

import commerce.system.support.AbstractApiTest
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/** 주문 컨트롤러 API를 하나씩 HTTP로. */
class OrderControllerApiTest : AbstractApiTest() {

    @Test
    fun `빈 장바구니로 주문하면 400과 CART_EMPTY를 준다`() {
        val r = orderApi.post("/users/1/orders")
        r.status shouldBe 400
        r.map["code"] shouldBe "CART_EMPTY"
    }

    @Test
    fun `남의 주문은 결제를 준비할 수 없다`() {
        val o = orderOf(1, product(10_000) to 1)
        val r = orderApi.post("/orders/$o/payments/prepare", mapOf("userId" to 2))
        r.status shouldBe 404
    }

    @Test
    fun `결제창이 돌려준 금액이 준비한 금액과 다르면 400과 AMOUNT_TAMPERED를 준다`() {
        val o = orderOf(1, product(10_000) to 1)
        val prep = orderApi.post("/orders/$o/payments/prepare", mapOf("userId" to 1)).map
        val r = orderApi.post("/orders/$o/payments/confirm",
            mapOf("userId" to 1, "paymentKey" to "pk", "paymentAttemptId" to prep["attemptId"], "amount" to 100))
        r.status shouldBe 400
        r.map["code"] shouldBe "AMOUNT_TAMPERED"
        pg.confirmCalls.get() shouldBe 0
    }
}
