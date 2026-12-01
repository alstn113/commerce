package com.commerce.e2e

import com.commerce.support.Http
import com.commerce.support.eventually
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.sql.DriverManager

class DisplayExhibitionEndToEndTest {
    private val environment = E2eEnv
    private val gateway = Http { environment.gatewayUrl }
    private val directDisplays = environment.displayUrls.map { displayUrl -> Http { displayUrl } }

    @Test
    fun `운영자가 gateway로 편성을 공개하면 고객이 실제 상품 이름과 가격으로 읽고 철회하면 두 서버 모두 곧 404다`() {
        val operator = gateway.withToken(tokenOf(admin = true))
        val productId = createProduct(operator, name = "전시용 ${System.nanoTime()}", price = 29_000)
        val exhibitionId = createExhibition(operator, productId)

        val published = operator.post(
            "/api/v1/display/admin/exhibitions/$exhibitionId/publish",
            mapOf("expectedVersion" to 2),
        )

        published.status shouldBe 200
        val viaGateway = gateway.get("/api/v1/display/exhibitions/$exhibitionId")
        viaGateway.status shouldBe 200
        val item = (((viaGateway.map["sections"] as List<*>).single() as Map<*, *>)["items"] as List<*>).single()
        (item as Map<*, *>)["price"] shouldBe 29_000
        item["soldOut"] shouldBe false
        directDisplays.forEach { display ->
            eventually { display.get("/api/v1/display/exhibitions/$exhibitionId").status shouldBe 200 }
        }

        operator.post("/api/v1/display/admin/exhibitions/$exhibitionId/withdraw").status shouldBe 200

        directDisplays.forEach { display ->
            eventually(timeoutMillis = WITHDRAW_TIMEOUT_MILLIS) {
                display.get("/api/v1/display/exhibitions/$exhibitionId").status shouldBe 404
            }
        }
        repeat(AFTER_WITHDRAW_POLLS) {
            directDisplays.forEach { display ->
                display.get("/api/v1/display/exhibitions/$exhibitionId").status shouldBe
                    404
            }
        }
        gateway.get("/api/v1/display/exhibitions/$exhibitionId").status shouldBe 404
    }

    @Test
    fun `관리 경로는 토큰이 없으면 401이고 일반 사용자는 403이며 내부 경로는 gateway에서 404다`() {
        val user = gateway.withToken(tokenOf(admin = false))

        gateway.get("/api/v1/display/admin/exhibitions").status shouldBe 401
        user.get("/api/v1/display/admin/exhibitions").status shouldBe 403
        gateway.get("/internal/v1/display/products?ids=1").status shouldBe 404
        gateway.get("/api/v1/display/other").status shouldBe 404
    }

    @Test
    fun `order의 전시 내부 API는 서비스 토큰 없이는 401이고 일반 JWT만으로는 403이다`() {
        val order = Http { environment.orderUrls.first() }
        val user = order.withToken(tokenOf(admin = false))

        order.get("/internal/v1/display/products?ids=1").status shouldBe 401
        user.get("/internal/v1/display/products?ids=1").status shouldBe 403
        order
            .withHeader("X-Internal-Service-Token", environment.internalServiceToken)
            .get("/internal/v1/display/products?ids=1")
            .status shouldBe 200
    }

    @Test
    fun `전시 조회는 한도를 넘으면 gateway가 429를 준다`() {
        val strict = Http { environment.strictGatewayUrl }

        val statuses = (1..STRICT_ATTEMPTS).map { strict.get("/api/v1/display/exhibitions/1").status }

        statuses.first() shouldBe 404
        statuses shouldContain 429
    }

    @Test
    fun `Redis에 닿지 않는 gateway는 전시 조회의 요청 제한을 풀고 그대로 통과시킨다`() {
        val withoutRedis = Http { environment.gatewayWithoutRedisUrl }

        val statuses = (1..STRICT_ATTEMPTS).map { withoutRedis.get("/api/v1/display/exhibitions/1").status }

        statuses.distinct() shouldBe listOf(404)
    }

    private fun createExhibition(operator: Http, productId: Long): Long {
        val created = operator.post(
            "/api/v1/display/admin/exhibitions",
            mapOf("title" to "겨울 맞이 기획전", "startAt" to "2026-01-01T00:00:00Z", "endAt" to "2099-01-01T00:00:00Z"),
        )
        val exhibitionId = (created.map["exhibitionId"] as Number).toLong()
        operator
            .put(
                "/api/v1/display/admin/exhibitions/$exhibitionId",
                mapOf(
                    "expectedVersion" to 1,
                    "title" to "겨울 맞이 기획전",
                    "startAt" to "2026-01-01T00:00:00Z",
                    "endAt" to "2099-01-01T00:00:00Z",
                    "sections" to listOf(
                        mapOf(
                            "title" to "신상품",
                            "type" to "PRODUCT_LIST",
                            "selectionType" to "MANUAL",
                            "sortOrder" to 0,
                            "status" to "PUBLISHED",
                            "startAt" to "2026-01-01T00:00:00Z",
                            "endAt" to "2099-01-01T00:00:00Z",
                            "productIds" to listOf(productId),
                        ),
                    ),
                ),
            ).status shouldBe 200
        return exhibitionId
    }

    private fun createProduct(operator: Http, name: String, price: Int): Long {
        val created = operator.post(
            "/api/v1/products",
            mapOf("name" to name, "price" to price, "stock" to PRODUCT_STOCK),
        )
        created.status shouldBe 200
        return (created.map["productId"] as Number).toLong()
    }

    private fun tokenOf(admin: Boolean): String {
        val email = "display-${System.nanoTime()}@example.com"
        val registered = gateway.post(
            path = "/api/v1/users",
            body = mapOf("email" to email, "password" to PASSWORD, "name" to "운영자"),
        )
        registered.status shouldBe 201
        val userId = (registered.map["userId"] as Number).toLong()
        if (admin) {
            DriverManager.getConnection(environment.url("user_db"), "root", "root").use { connection ->
                connection.prepareStatement("UPDATE users SET role = 'ADMIN' WHERE id = ?").use { statement ->
                    statement.setLong(1, userId)
                    statement.executeUpdate()
                }
            }
        }
        val login = gateway.post(path = "/api/v1/auth/tokens", body = mapOf("email" to email, "password" to PASSWORD))
        login.status shouldBe 200
        return login.map["accessToken"] as String
    }

    companion object {
        private const val PASSWORD = "password-1234"
        private const val PRODUCT_STOCK = 3
        private const val WITHDRAW_TIMEOUT_MILLIS = 10_000L
        private const val AFTER_WITHDRAW_POLLS = 10
        private const val STRICT_ATTEMPTS = 8
    }
}
