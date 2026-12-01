package com.commerce.order.ordering.presentation

import com.commerce.order.OrderIntegrationTest
import com.commerce.support.Http
import com.commerce.support.TestClock
import com.commerce.support.TestJwt
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Duration
import java.util.Base64
import java.util.UUID

class OrderControllerApiTest : OrderIntegrationTest() {
    private fun cartSkuQuantities(user: Http): Map<Long, Int> {
        @Suppress("UNCHECKED_CAST")
        val lines = user.get("/api/v1/cart").body as List<Map<String, Any?>>
        return lines.associate { line -> (line["skuId"] as Number).toLong() to (line["quantity"] as Number).toInt() }
    }

    private fun withSubject(accessToken: String, subject: String): String {
        val (header, payload, signature) = accessToken.split('.')
        val claims = String(Base64.getUrlDecoder().decode(payload))
        val forgedClaims = claims.replace(Regex("\"sub\":\"\\d+\""), "\"sub\":\"$subject\"")
        forgedClaims shouldNotBe claims
        val forgedPayload = Base64.getUrlEncoder().withoutPadding().encodeToString(forgedClaims.toByteArray())
        return "$header.$forgedPayload.$signature"
    }

    @Test
    fun `고른 줄만 결제로 장바구니에서 빠지고 고르지 않은 줄은 남는다`() {
        val red = skuOf(product(10_000))
        val blue = skuOf(product(20_000))
        val user = orderApi.asUser(1)
        user.post("/api/v1/cart/items/$red", mapOf("quantity" to 2)).status shouldBe 200
        user.post("/api/v1/cart/items/$blue", mapOf("quantity" to 3)).status shouldBe 200

        val orderId = placeOrder(userId = 1, skuIds = setOf(red))

        cartSkuQuantities(user) shouldBe mapOf(red to 2, blue to 3)
        pay(orderId = orderId, userId = 1).code shouldBe "PAID"
        cartSkuQuantities(user) shouldBe mapOf(blue to 3)
    }

    @Test
    fun `남의 주문은 결제를 준비할 수 없다`() {
        val orderId = orderOf(1, product(10_000) to 1)
        val response = orderApi.asUser(2).post("/api/v1/orders/$orderId/payments/prepare", mapOf<String, Any?>())
        response.status shouldBe 404
    }

    @Test
    fun `결제창이 돌려준 금액이 준비한 금액과 다르면 400과 AMOUNT_TAMPERED를 준다`() {
        val orderId = orderOf(1, product(10_000) to 1)
        val prepared = orderApi.asUser(1).post("/api/v1/orders/$orderId/payments/prepare", mapOf<String, Any?>()).map
        val response = orderApi.asUser(1).post(
            "/api/v1/orders/$orderId/payments/confirm",
            mapOf("paymentKey" to "pk", "paymentAttemptId" to prepared["attemptId"], "amount" to 100),
        )
        response.status shouldBe 400
        response.map["code"] shouldBe "AMOUNT_TAMPERED"
        fakeTossPayments.confirmCalls.get() shouldBe 0
    }

    @Test
    fun `토큰이 없으면 401과 UNAUTHORIZED를 준다`() {
        val response = orderApi.post("/api/v1/checkouts")
        response.status shouldBe 401
        response.map["code"] shouldBe "UNAUTHORIZED"
    }

    @Test
    fun `X-User-Id 헤더를 위조해도 토큰의 사용자로만 처리해 남의 주문을 볼 수 없다`() {
        val orderId = orderOf(2, product(10_000) to 1)
        orderApi.withHeader("X-User-Id", "2").get("/api/v1/orders/$orderId").status shouldBe 401
        orderApi
            .asUser(1)
            .withHeader("X-User-Id", "2")
            .get("/api/v1/orders/$orderId")
            .status shouldBe 404
        orderApi.asUser(2).get("/api/v1/orders/$orderId").status shouldBe 200
    }

    @Test
    fun `토큰의 사용자 ID를 바꾸면 서명이 맞지 않아 401을 준다`() {
        val orderId = orderOf(2, product(10_000) to 1)
        val forged = withSubject(accessToken = TestJwt.token(1), subject = "2")
        val response = orderApi.withToken(forged).get("/api/v1/orders/$orderId")
        response.status shouldBe 401
        response.map["code"] shouldBe "UNAUTHORIZED"
    }

    @Test
    fun `만료된 토큰은 401을 준다`() {
        val issuedAt = Clock.systemUTC().instant().minus(Duration.ofHours(1))
        val expired = TestJwt.signed(TestJwt.claims(subject = "1", issuedAt = issuedAt))
        orderApi.withToken(expired).get("/api/v1/cart").status shouldBe 401
    }

    @Test
    fun `남의 주문은 조회도 취소도 할 수 없다`() {
        val (orderId, _) = paidOrder(null, product(10_000) to 1)
        orderApi.asUser(1).get("/api/v1/orders/$orderId").status shouldBe 200
        orderApi.asUser(2).get("/api/v1/orders/$orderId").status shouldBe 404
        orderApi
            .asUser(2)
            .withHeader("Idempotency-Key", UUID.randomUUID().toString())
            .post("/api/v1/orders/$orderId/cancel", mapOf<String, Any?>())
            .status shouldBe 409
        orderStatus(orderId) shouldBe "PAID"
    }

    @Test
    fun `고객이 본문에 판매자 귀책을 넣어도 고객 귀책으로 취소해 보상 쿠폰을 주지 않는다`() {
        val userCouponId = issued(
            templateId = template(validDays = 1),
            userId = 1,
        )
        val (orderId, _) = paidOrder(userCouponId, product(20_000) to 1)
        TestClock.advance(Duration.ofDays(2))
        orderApi
            .withoutContract()
            .asUser(1)
            .withHeader("Idempotency-Key", UUID.randomUUID().toString())
            .post("/api/v1/orders/$orderId/cancel", mapOf("fault" to "SELLER"))
            .status shouldBe
            200
        relayAll()
        orderResultOf(orderId).couponResult shouldBe "NOT_RESTORED"
    }
}
