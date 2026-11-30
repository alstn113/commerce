package com.commerce.order.ordering.presentation

import com.commerce.order.config.InternalServiceAuthorizationManager.Companion.INTERNAL_SERVICE_TOKEN_HEADER
import com.commerce.system.support.AbstractApiTest
import com.commerce.system.support.Env
import com.commerce.system.support.Http
import com.commerce.system.support.HttpResult
import com.commerce.system.support.TestClock
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.time.Duration
import java.time.Instant

class InternalProductSalesControllerApiTest : AbstractApiTest() {
    private val internalApi: Http by lazy {
        orderApi.withHeader(INTERNAL_SERVICE_TOKEN_HEADER, Env.internalServiceToken)
    }

    @Test
    fun `서비스 토큰이 있는 호출만 판매 집계를 읽는다`() {
        val from = TestClock.instant()
        val to = from.plusSeconds(1)
        val path = salesPath(from = from, to = to)
        val topPath = topPath(from = from, to = to, limit = 10)

        orderApi.get(path).status shouldBe 401
        orderApi.get(topPath).status shouldBe 401
        orderApi.asUser(1).get(path).status shouldBe 403
        orderApi.asAdmin().get(topPath).status shouldBe 403
        internalApi.get(path).status shouldBe 200
        internalApi.get(topPath).status shouldBe 200
    }

    @Test
    fun `창 안에서 승인된 주문의 상품별 수량을 상품 ID 순으로 준다`() {
        val firstProductId = product(1_000)
        val secondProductId = product(2_000)
        payOrder(1, secondProductId to 2, firstProductId to 1)
        payOrder(2, firstProductId to 3)
        val from = TestClock.instant()

        val response = internalApi.get(salesPath(from = from, to = from.plusSeconds(1)))

        response.status shouldBe 200
        response.map["items"] shouldBe listOf(
            mapOf("productId" to firstProductId.toInt(), "quantity" to 4),
            mapOf("productId" to secondProductId.toInt(), "quantity" to 2),
        )
        response.map["nextCursor"] shouldBe null
    }

    @Test
    fun `pageOrders로 나누면 nextCursor로 이어 읽고 끝나면 nextCursor가 null이다`() {
        val productId = product(1_000)
        payOrder(1, productId to 1)
        payOrder(2, productId to 2)
        payOrder(3, productId to 4)
        val from = TestClock.instant()
        val to = from.plusSeconds(1)

        val first = internalApi.get(salesPath(from = from, to = to, extra = "&pageOrders=2"))
        val firstCursor = first.map["nextCursor"] as String
        val second = internalApi.get(salesPath(from = from, to = to, extra = "&pageOrders=2&cursor=$firstCursor"))

        val quantities = listOf(first, second).flatMap { page ->
            (page.map["items"] as List<*>).map { item -> (item as Map<*, *>)["quantity"] as Int }
        }
        quantities.sum() shouldBe 7
        second.status shouldBe 200
        second.map["nextCursor"] shouldBe null
    }

    @Test
    fun `내부 응답은 계약 fixture와 같은 필드를 가진다`() {
        val productId = product(1_000)
        payOrder(1, productId to 1)
        payOrder(2, productId to 2)
        val from = TestClock.instant()
        val to = from.plusSeconds(1)

        val middlePage = internalApi.get(salesPath(from = from, to = to, extra = "&pageOrders=1"))
        val lastPage = internalApi.get(salesPath(from = from, to = to, extra = "&pageOrders=3"))

        shapeOf(middlePage.body) shouldBe shapeOf(fixture("sales-response"))
        shapeOf(lastPage.body) shouldBe shapeOf(fixture("sales-last-response"))
    }

    @Test
    fun `상위 판매는 수량이 많은 순으로 limit까지만 준다`() {
        val firstProductId = product(1_000)
        val secondProductId = product(2_000)
        val thirdProductId = product(3_000)
        payOrder(1, firstProductId to 1, secondProductId to 3, thirdProductId to 2)
        val from = TestClock.instant()

        val response = internalApi.get(topPath(from = from, to = from.plusSeconds(1), limit = 2))

        response.status shouldBe 200
        response.map["items"] shouldBe listOf(
            mapOf("productId" to secondProductId.toInt(), "quantity" to 3),
            mapOf("productId" to thirdProductId.toInt(), "quantity" to 2),
        )
    }

    @Test
    fun `창이 하루를 넘거나 거꾸로이거나 비어 있으면 400이다`() {
        val from = TestClock.instant()
        val invalidWindows = listOf(
            from to from.plus(Duration.ofHours(24)).plusSeconds(1),
            from to from.minusSeconds(1),
            from to from,
        )

        invalidWindows.forEach { (windowFrom, windowTo) ->
            expectInvalid(internalApi.get(salesPath(from = windowFrom, to = windowTo)))
            expectInvalid(internalApi.get(topPath(from = windowFrom, to = windowTo, limit = 10)))
        }
        internalApi.get(salesPath(from = from, to = from.plus(Duration.ofHours(24)))).status shouldBe 200
    }

    @Test
    fun `pageOrders와 limit가 범위를 벗어나면 400이다`() {
        val from = TestClock.instant()
        val to = from.plusSeconds(1)

        expectInvalid(internalApi.get(salesPath(from = from, to = to, extra = "&pageOrders=0")))
        expectInvalid(internalApi.get(salesPath(from = from, to = to, extra = "&pageOrders=5001")))
        internalApi.get(salesPath(from = from, to = to, extra = "&pageOrders=5000")).status shouldBe 200
        expectInvalid(internalApi.get(topPath(from = from, to = to, limit = 0)))
        expectInvalid(internalApi.get(topPath(from = from, to = to, limit = 501)))
        internalApi.get(topPath(from = from, to = to, limit = 500)).status shouldBe 200
    }

    @Test
    fun `읽을 수 없는 cursor는 400이다`() {
        val from = TestClock.instant()
        val to = from.plusSeconds(1)

        expectInvalid(internalApi.get(salesPath(from = from, to = to, extra = "&cursor=not-a-cursor")))
        expectInvalid(internalApi.get(salesPath(from = from, to = to, extra = "&cursor=Zm9v")))
    }

    @Test
    fun `필수 파라미터가 없거나 시각 형식이 틀리면 400이다`() {
        internalApi.get("/internal/v1/product-sales?to=2026-11-26T03:00:00Z").status shouldBe 400
        internalApi.get("/internal/v1/product-sales?from=2026-11-26T03:00:00Z").status shouldBe 400
        internalApi.get("/internal/v1/product-sales?from=yesterday&to=today").status shouldBe 400
        internalApi.get(
            "/internal/v1/product-sales/top?from=2026-11-26T03:00:00Z&to=2026-11-26T04:00:00Z",
        ).status shouldBe
            400
    }

    private fun shapeOf(body: Any?): Map<String, Any> {
        val response = body as Map<*, *>
        val firstItem = (response["items"] as List<*>).first() as Map<*, *>
        return mapOf(
            "fields" to response.keys,
            "itemFields" to firstItem.keys,
            "hasNextCursor" to (response["nextCursor"] != null),
        )
    }

    private fun fixture(name: String): Any? {
        val text = checkNotNull(
            javaClass.getResource("/contracts/order-internal-product-sales/v1/$name.json"),
        ).readText()
        return jacksonObjectMapper().readValue(text, Any::class.java)
    }

    private fun payOrder(userId: Long, vararg lines: Pair<Long, Int>) {
        val orderId = orderOf(userId, *lines)
        pay(
            orderId = orderId,
            userId = userId,
        ).code shouldBe "PAID"
    }

    private fun expectInvalid(response: HttpResult) {
        response.status shouldBe 400
        response.map["code"] shouldBe "INVALID_PRODUCT_SALES_QUERY"
    }

    private fun salesPath(from: Instant, to: Instant, extra: String = ""): String {
        return "/internal/v1/product-sales?from=$from&to=$to$extra"
    }

    private fun topPath(from: Instant, to: Instant, limit: Int): String {
        return "/internal/v1/product-sales/top?from=$from&to=$to&limit=$limit"
    }
}
