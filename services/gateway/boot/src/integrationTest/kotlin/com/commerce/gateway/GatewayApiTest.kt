package com.commerce.gateway

import com.commerce.support.Containers
import com.commerce.support.Http
import com.commerce.support.HttpResult
import com.commerce.support.InternalService
import com.commerce.support.eventually
import com.commerce.support.valkeyCli
import io.kotest.assertions.withClue
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.net.Socket
import java.net.URI

class GatewayApiTest {
    private val gateway = Http { GatewayEnv.gatewayUrl }
    private val strictGateway = Http { GatewayEnv.strictGatewayUrl }
    private val gatewayWithoutRedis = Http { GatewayEnv.gatewayWithoutRedisUrl }
    private val internalCaller = gateway.withHeader(INTERNAL_SERVICE_TOKEN_HEADER, InternalService.TOKEN)

    @BeforeEach
    fun clean() {
        Containers.valkey.valkeyCli("FLUSHALL")
        GatewayEnv.upstream.reset()
    }

    @Test
    fun `로그인 호출이 한도를 넘으면 429이고 기다리면 다시 통과한다`() {
        val results = statuses { login(strictGateway) }

        results.first() shouldBe 401
        results shouldContain 429
        eventually { login(strictGateway).status shouldBe 401 }
    }

    @Test
    fun `선착순 행사 조회도 제한 경로를 거쳐 쿠폰에 전달한다`() {
        val availability = statuses { strictGateway.get("/api/v1/coupon-templates/1/entries/availability") }

        availability.first() shouldBe 401
        availability shouldContain 429
    }

    @Test
    fun `선착순 결과 조회가 한도를 넘으면 429이다`() {
        val entries = statuses { strictGateway.get("/api/v1/coupon-templates/1/entries/me") }

        entries.first() shouldBe 401
        entries shouldContain 429
    }

    @Test
    fun `주문서 만들기 호출이 한도를 넘으면 429이고 기다리면 다시 통과한다`() {
        val results = statuses { createCheckout(strictGateway) }

        results.first() shouldBe 401
        results shouldContain 429
        eventually { createCheckout(strictGateway).status shouldBe 401 }
    }

    @Test
    fun `주문서·주문·장바구니의 쓰기는 경로와 메서드가 달라도 모두 한도가 걸려 넘으면 429이다`() {
        val writes = mapOf<String, () -> HttpResult>(
            "POST /api/v1/checkouts" to { createCheckout(strictGateway) },
            "PUT /api/v1/checkouts/1/coupon" to {
                strictGateway.put("/api/v1/checkouts/1/coupon", mapOf("userCouponId" to null))
            },
            "POST /api/v1/checkouts/1/orders" to {
                strictGateway.post("/api/v1/checkouts/1/orders", mapOf("expectedAmount" to 1_000))
            },
            "POST /api/v1/orders/1/cancel" to { strictGateway.post("/api/v1/orders/1/cancel") },
            "POST $ABANDON_PATH" to { strictGateway.post(ABANDON_PATH) },
            "POST /api/v1/orders/1/payments/prepare" to { strictGateway.post("/api/v1/orders/1/payments/prepare") },
            "POST /api/v1/cart/items/1" to {
                strictGateway.post("/api/v1/cart/items/1", mapOf("quantity" to 1))
            },
            "PUT /api/v1/cart/items/1" to { strictGateway.put("/api/v1/cart/items/1", mapOf("quantity" to 2)) },
            "DELETE /api/v1/cart/items/1" to { strictGateway.delete("/api/v1/cart/items/1") },
        )

        writes.forEach { (name, call) ->
            Containers.valkey.valkeyCli("FLUSHALL")
            withClue(name) { statuses(call) shouldContain 429 }
        }
    }

    @Test
    fun `주문서·주문·장바구니의 읽기는 쓰기 한도를 다 써도 429가 나오지 않는다`() {
        statuses { createCheckout(strictGateway) } shouldContain 429

        listOf("/api/v1/cart", "/api/v1/checkouts/1", "/api/v1/orders", "/api/v1/orders/1").forEach { path ->
            withClue(path) { statuses { strictGateway.get(path) }.toSet() shouldBe setOf(401) }
        }
    }

    @Test
    fun `한도가 없는 경로는 429가 나오지 않는다`() {
        statuses { strictGateway.get("/.well-known/jwks.json") }.toSet() shouldBe setOf(200)
    }

    @Test
    fun `Redis에 닿지 못해도 요청 제한 때문에 막히지 않는다`() {
        statuses { login(gatewayWithoutRedis) }.toSet() shouldBe setOf(401)
    }

    @Test
    fun `내부·개발·운영 경로는 서비스 토큰을 실어도 앞문에서 404로 막히고 업스트림에 닿지 않는다`() {
        listOf(
            internalCaller.get("/internal/v1/usages?usageId=a_1"),
            internalCaller.post("/internal/v1/coupons/1/reserve", mapOf("orderId" to 1)),
            internalCaller.get("/dev/consistency"),
            internalCaller.post("/dev/toss/authenticate", mapOf("orderId" to "a_1", "amount" to 1_000)),
            internalCaller.get("/actuator/health"),
        ).forEach { response ->
            response.status shouldBe 404
            response.map["error"] shouldBe "Not Found"
            response.map["code"] shouldBe null
        }

        GatewayEnv.upstream.requests.shouldBeEmpty()
    }

    @Test
    fun `경로를 우회해 내부 경로를 부르려는 요청은 400으로 막히고 업스트림에 닿지 않는다`() {
        statusOfRawPath("/.well-known/jwks.json") shouldBe 200
        statusOfRawPath(ABANDON_PATH) shouldBe 401

        listOf(
            "/api/v1/coupon-templates/../internal/v1/usages?usageId=a_1",
            "/api/v1/coupon-templates/%2e%2e/internal/v1/usages?usageId=a_1",
            "/api/v1/coupon-templates/..;/internal/v1/usages?usageId=a_1",
            "/api/v1/coupon-templates/%2e%2e%2finternal/v1/usages?usageId=a_1",
            "/api/v1/coupon-templates/..%5cinternal/v1/usages?usageId=a_1",
            "//internal/v1/usages?usageId=a_1",
            "/api/v1/coupon-templates//internal/v1/usages?usageId=a_1",
        ).forEach { path ->
            withClue(path) {
                statusOfRawPath(path) shouldBe 400
            }
        }

        GatewayEnv.upstream.requests.map { request -> request.path } shouldBe
            listOf("/.well-known/jwks.json", ABANDON_PATH.substringBefore('?'))
    }

    @Test
    fun `라우트에 없는 경로와 메서드는 404이고 업스트림에 닿지 않는다`() {
        gateway.get("/nothing").status shouldBe 404
        gateway.get("/").status shouldBe 404
        gateway.delete("/api/v1/users").status shouldBe 404
        gateway.delete("/api/v1/products").status shouldBe 404

        GatewayEnv.upstream.requests.shouldBeEmpty()
    }

    @Test
    fun `gateway는 토큰을 검사하지 않고 그대로 넘겨 서비스가 401을 준다`() {
        val response = Http(accessToken = "not-a-jwt") { GatewayEnv.gatewayUrl }.get("/api/v1/cart")

        response.status shouldBe 401
        response.map["code"] shouldBe "UNAUTHORIZED"
        GatewayEnv.upstream.requests
            .single()
            .authorization shouldBe "Bearer not-a-jwt"
    }

    @Test
    fun `주문서 경로는 주문과 같은 order 라우트로 토큰을 그대로 넘긴다`() {
        val user = Http(accessToken = "not-a-jwt") { GatewayEnv.gatewayUrl }

        user.post("/api/v1/checkouts", mapOf("skuIds" to listOf(1)))
        user.put("/api/v1/checkouts/1/coupon", mapOf("userCouponId" to null))
        user.get("/api/v1/checkouts/1")
        user.post("/api/v1/checkouts/1/orders", mapOf("expectedAmount" to 1_000))

        GatewayEnv.upstream.requests.map { request -> request.method to request.path } shouldBe
            listOf(
                "POST" to "/api/v1/checkouts",
                "PUT" to "/api/v1/checkouts/1/coupon",
                "GET" to "/api/v1/checkouts/1",
                "POST" to "/api/v1/checkouts/1/orders",
            )
        GatewayEnv.upstream.requests.all { request -> request.authorization == "Bearer not-a-jwt" } shouldBe true
    }

    private fun createCheckout(client: Http): HttpResult {
        return client.post("/api/v1/checkouts", mapOf("skuIds" to listOf(1)))
    }

    private fun login(client: Http): HttpResult {
        return client.post(
            path = "/api/v1/auth/tokens",
            body = mapOf("email" to "nobody@example.com", "password" to "password-1234"),
        )
    }

    private fun statuses(call: () -> HttpResult): List<Int> {
        return (1..ATTEMPTS).map { call().status }
    }

    private fun statusOfRawPath(path: String): Int {
        val uri = URI.create(GatewayEnv.gatewayUrl)
        val request = "GET $path HTTP/1.1\r\nHost: ${uri.host}\r\n" +
            "$INTERNAL_SERVICE_TOKEN_HEADER: ${InternalService.TOKEN}\r\nConnection: close\r\n\r\n"
        return Socket(uri.host, uri.port).use { socket ->
            socket.getOutputStream().write(request.toByteArray())
            socket
                .getInputStream()
                .bufferedReader()
                .readLine()
                .split(' ')[1]
                .toInt()
        }
    }

    companion object {
        private const val ATTEMPTS = 10
        private const val INTERNAL_SERVICE_TOKEN_HEADER = "X-Internal-Service-Token"
        private const val ABANDON_PATH = "/api/v1/orders/1/payments/123e4567-e89b-12d3-a456-426614174000/abandon"
    }
}
