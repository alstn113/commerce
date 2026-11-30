package com.commerce.order.product.presentation

import com.commerce.order.OrderIntegrationTest
import com.commerce.order.config.InternalServiceAuthorizationManager.Companion.INTERNAL_SERVICE_TOKEN_HEADER
import com.commerce.order.product.application.dto.NewSku
import com.commerce.support.Containers
import com.commerce.support.Contracts
import com.commerce.support.Http
import com.commerce.support.HttpResult
import com.commerce.support.InternalService
import com.commerce.support.eventually
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.junit.jupiter.api.Test
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.sql.DriverManager
import java.time.Duration
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class InternalDisplayProductApiTest : OrderIntegrationTest() {
    private val internalApi: Http by lazy {
        orderApi.withHeader(INTERNAL_SERVICE_TOKEN_HEADER, InternalService.TOKEN)
    }

    @Test
    fun `서비스 토큰이 없거나 틀린 호출은 401이고 JWT만으로는 403이며 토큰이 있어야 읽는다`() {
        val path = "/internal/v1/display/products?ids=1"

        orderApi.get(path).status shouldBe 401
        orderApi.withHeader(INTERNAL_SERVICE_TOKEN_HEADER, "wrong").get(path).status shouldBe 401
        orderApi.asUser(1).get(path).status shouldBe 403
        orderApi.asAdmin().get(path).status shouldBe 403
        internalApi.get(path).status shouldBe 200
    }

    @Test
    fun `ids는 100개까지만 받고 없거나 비면 400이다`() {
        val hundred = (1..100).joinToString(",")
        val overHundred = (1..101).joinToString(",")

        internalApi.get("/internal/v1/display/products?ids=$hundred").status shouldBe 200
        internalApi.get("/internal/v1/display/products?ids=$overHundred").status shouldBe 400
        internalApi.get("/internal/v1/display/products?ids=").status shouldBe 400
        internalApi.get("/internal/v1/display/products").status shouldBe 400
        internalApi.get("/internal/v1/display/products?ids=abc").status shouldBe 400
    }

    @Test
    fun `응답은 계약 fixture와 같은 필드만 갖고 없는 id는 응답에서 빠진다`() {
        val onSaleId = product(299_000, stock = 5, name = "애플워치 SE 44mm")
        val soldOutId = product(9_900, stock = 0, name = "무선 충전 패드")

        val response = internalApi.get("/internal/v1/display/products?ids=$soldOutId,987654,$onSaleId,$onSaleId")

        response.status shouldBe 200
        val items = items(response)
        items.map { item -> item["productId"] } shouldBe listOf(onSaleId, soldOutId).map { id -> id.toInt() }
        val fixtureItems = fixtureItems()
        items.forEach { item -> item.keys shouldBe fixtureItems.first().keys }
        items.first()["purchasable"] shouldBe true
        items.first()["price"] shouldBe 299_000
        items.first()["status"] shouldBe "ON_SALE"
        items.first()["version"] shouldBe 1
        items[1]["purchasable"] shouldBe false
        fixtureItems.map { item -> item["purchasable"] } shouldBe listOf(true, false)
    }

    @Test
    fun `가격은 판매중 SKU의 대표가이고 판매중이 아닌 SKU의 재고는 구매 가능에 세지 않는다`() {
        val created = productWithSkus(
            skus = listOf(
                NewSku(price = 30_000, stock = 0, firstOptionValue = "빨강", secondOptionValue = "M"),
                NewSku(price = 20_000, stock = 3, firstOptionValue = "파랑", secondOptionValue = "M"),
                NewSku(price = 25_000, stock = 0, firstOptionValue = "파랑", secondOptionValue = "L"),
            ),
        )

        val item = items(internalApi.get("/internal/v1/display/products?ids=${created.productId}")).single()

        item["price"] shouldBe 20_000
        item["purchasable"] shouldBe true
    }

    @Test
    fun `판매중지와 삭제 상품은 상태 그대로 주고 구매 가능하지 않다`() {
        val suspendedId = product(20_000)
        val deletedId = product(30_000)
        orderApi.asAdmin().patch("/api/v1/products/$suspendedId", mapOf("status" to "SUSPENDED"))
        orderApi.asAdmin().delete("/api/v1/products/$deletedId")

        val result = items(internalApi.get("/internal/v1/display/products?ids=$suspendedId,$deletedId"))

        result.map { item -> item["status"] } shouldBe listOf("SUSPENDED", "DELETED")
        result.map { item -> item["purchasable"] } shouldBe listOf(false, false)
    }

    @Test
    fun `전시 몫이 가득 차면 새 요청은 바로 503 PRODUCT_READ_BUSY이고 일반 상품 조회 칸은 쓰지 않는다`() {
        val productId = product(10_000)
        val path = "/internal/v1/display/products?ids=$productId"
        val pool = Executors.newFixedThreadPool(DISPLAY_SLOTS)

        lockTable("products") {
            val slow = (1..DISPLAY_SLOTS).map { pool.submit<HttpResult> { internalApi.get(path) } }
            eventually { blockedStatements() shouldBe DISPLAY_SLOTS }

            val startedAt = System.nanoTime()
            val rejected = internalApi.get(path)
            val rejectedElapsed = Duration.ofNanos(System.nanoTime() - startedAt)
            val lookup = internalApi.get("/internal/v1/products?ids=$productId")

            rejected.status shouldBe 503
            rejected.map["code"] shouldBe "PRODUCT_READ_BUSY"
            (rejectedElapsed < Duration.ofMillis(500)) shouldBe true
            lookup.map["code"] shouldNotBe "PRODUCT_READ_BUSY"
            slow.forEach { response ->
                response.get(TIMEOUT_SECONDS, TimeUnit.SECONDS).map["code"] shouldBe "PRODUCT_READ_TIMEOUT"
            }
        }
        pool.shutdownNow()

        internalApi.get(path).status shouldBe 200
    }

    @Test
    fun `일반 상품 조회 칸이 가득 차도 전시 조회는 자기 몫으로 돈다`() {
        val productId = product(10_000)
        val lookupPath = "/internal/v1/products?ids=$productId"
        val pool = Executors.newFixedThreadPool(LOOKUP_SLOTS)

        lockTable("products") {
            val slow = (1..LOOKUP_SLOTS).map { pool.submit<HttpResult> { internalApi.get(lookupPath) } }
            eventually { blockedStatements() shouldBe LOOKUP_SLOTS }

            val lookup = internalApi.get(lookupPath)
            val display = internalApi.get("/internal/v1/display/products?ids=$productId")

            lookup.map["code"] shouldBe "PRODUCT_READ_BUSY"
            display.map["code"] shouldBe "PRODUCT_READ_TIMEOUT"
            slow.forEach { response -> response.get(TIMEOUT_SECONDS, TimeUnit.SECONDS) }
        }
        pool.shutdownNow()
    }

    @Test
    fun `SKU 재고 합계 쿼리가 막혀도 조회 기한에 503 PRODUCT_READ_TIMEOUT으로 끝나고 전시 몫을 돌려준다`() {
        val productId = product(10_000)
        val path = "/internal/v1/display/products?ids=$productId"

        lockTable("skus") {
            val startedAt = System.nanoTime()
            val response = internalApi.get(path)
            val elapsed = Duration.ofNanos(System.nanoTime() - startedAt)

            response.status shouldBe 503
            response.map["code"] shouldBe "PRODUCT_READ_TIMEOUT"
            (elapsed < Duration.ofMillis(1_800)) shouldBe true
        }

        internalApi.get(path).status shouldBe 200
    }

    private fun items(response: HttpResult): List<Map<String, Any?>> {
        @Suppress("UNCHECKED_CAST")
        return response.map["items"] as List<Map<String, Any?>>
    }

    private fun fixtureItems(): List<Map<String, Any?>> {
        val text = Contracts.fixture(FIXTURE)

        @Suppress("UNCHECKED_CAST")
        return (jacksonObjectMapper().readValue(text, Map::class.java)["items"]) as List<Map<String, Any?>>
    }

    private fun lockTable(table: String, block: () -> Unit) {
        DriverManager
            .getConnection(
                Containers.mysql.jdbcUrl,
                Containers.mysql.username,
                Containers.mysql.password,
            ).use { connection ->
                connection.createStatement().use { statement -> statement.execute("LOCK TABLES $table WRITE") }
                try {
                    block()
                } finally {
                    connection.createStatement().use { statement -> statement.execute("UNLOCK TABLES") }
                }
            }
    }

    private fun blockedStatements(): Int {
        return orderDatabase
            .sql("SELECT COUNT(*) FROM information_schema.processlist WHERE state = 'Waiting for table metadata lock'")
            .query(Int::class.java)
            .single()
    }

    companion object {
        private const val FIXTURE = "order-internal-display-products/v1/lookup-response.json"
        private const val DISPLAY_SLOTS = 2
        private const val LOOKUP_SLOTS = 6
        private const val TIMEOUT_SECONDS = 30L
    }
}
