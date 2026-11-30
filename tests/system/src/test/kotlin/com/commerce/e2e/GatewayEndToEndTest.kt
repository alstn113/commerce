package com.commerce.e2e

import com.commerce.coupon.config.InternalServiceAuthorizationManager.Companion.INTERNAL_SERVICE_TOKEN_HEADER
import com.commerce.system.support.Http
import com.commerce.system.support.HttpResult
import io.kotest.assertions.withClue
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.net.Socket
import java.net.URI

class GatewayEndToEndTest {
    private val environment = E2eEnv
    private val gateway = Http { environment.gatewayUrl }
    private val strictGateway = Http { environment.strictGatewayUrl }
    private val gatewayWithoutRedis = Http { environment.gatewayWithoutRedisUrl }
    private val internalCaller = gateway.withHeader(INTERNAL_SERVICE_TOKEN_HEADER, environment.internalServiceToken)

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
        val uri = URI.create(environment.gatewayUrl)
        val request = "GET $path HTTP/1.1\r\nHost: ${uri.host}\r\n" +
            "$INTERNAL_SERVICE_TOKEN_HEADER: ${environment.internalServiceToken}\r\nConnection: close\r\n\r\n"
        return Socket(uri.host, uri.port).use { socket ->
            socket.getOutputStream().write(request.toByteArray())
            socket.getInputStream().bufferedReader().readLine().split(' ')[1].toInt()
        }
    }

    @Test
    fun `로그인 호출이 한도를 넘으면 429이고 기다리면 다시 통과한다`() {
        val results = statuses { login(strictGateway) }

        results.first() shouldBe 401
        results shouldContain 429
        eventually { login(strictGateway).status shouldBe 401 }
    }

    @Test
    fun `선착순 입장과 대기열은 같은 한도를 나눠 쓰고 넘으면 429이다`() {
        val entries = statuses { strictGateway.get("/api/v1/coupon-templates/1/entries/me") }

        entries.first() shouldBe 401
        entries shouldContain 429
        eventually { strictGateway.get("/api/v1/coupon-templates/1/queue/me").status shouldBe 401 }
        statuses { strictGateway.post("/api/v1/coupon-templates/1/queue") } shouldContain 429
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
    fun `내부·개발·운영 경로는 서비스 토큰을 실어도 앞문에서 404로 막힌다`() {
        val direct = Http(headers = mapOf(INTERNAL_SERVICE_TOKEN_HEADER to environment.internalServiceToken)) {
            environment.couponUrl
        }
        direct.get("/internal/v1/usages?usageId=a_1").map["code"] shouldBe "USAGE_NOT_FOUND"

        listOf(
            internalCaller.get("/internal/v1/usages?usageId=a_1"),
            internalCaller.post("/internal/v1/coupons/1/reserve", mapOf("orderId" to 1)),
            internalCaller.post("/internal/v1/usages/a_1/confirm", mapOf("orderId" to 1)),
            internalCaller.get("/dev/consistency"),
            internalCaller.post("/dev/toss/authenticate", mapOf("orderId" to "a_1", "amount" to 1_000)),
            internalCaller.get("/actuator/health"),
        ).forEach { response ->
            response.status shouldBe 404
            response.map["error"] shouldBe "Not Found"
            response.map["code"] shouldBe null
        }
    }

    @Test
    fun `경로를 우회해 내부 경로를 부르려는 요청은 400으로 막힌다`() {
        statusOfRawPath("/.well-known/jwks.json") shouldBe 200
        statusOfRawPath("/api/v1/orders/1/payments/123e4567-e89b-12d3-a456-426614174000/abandon") shouldBe 401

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
    }

    @Test
    fun `라우트에 없는 경로와 메서드는 404이다`() {
        gateway.get("/nothing").status shouldBe 404
        gateway.get("/").status shouldBe 404
        gateway.delete("/api/v1/users").status shouldBe 404
        gateway.delete("/api/v1/products").status shouldBe 404
    }

    @Test
    fun `gateway는 토큰을 검사하지 않고 그대로 넘겨 서비스가 401을 준다`() {
        val response = Http(accessToken = "not-a-jwt") { environment.gatewayUrl }.get("/api/v1/cart")

        response.status shouldBe 401
        response.map["code"] shouldBe "UNAUTHORIZED"
    }

    companion object {
        private const val ATTEMPTS = 10
    }
}
