package com.commerce.catalog.ranking.presentation

import com.commerce.catalog.CatalogIntegrationTest
import com.commerce.catalog.common.domain.ProductStatus
import com.commerce.catalog.ranking.application.dto.RefreshPopularSnapshotResult
import com.commerce.support.TestClock
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldStartWith
import org.junit.jupiter.api.Test
import tools.jackson.databind.JsonNode
import tools.jackson.databind.ObjectMapper
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

class PopularProductsControllerApiTest : CatalogIntegrationTest() {
    private val objectMapper = jacksonObjectMapper()
    private val httpClient = HttpClient.newHttpClient()

    @Test
    fun `인증 없이 순위와 이름과 가격을 주고 판매 수량은 주지 않는다`() {
        publish(listOf(101L to 5L, 102L to 3L))

        val response = get("/api/v1/catalog/popular")

        response.status shouldBe 200
        val body = response.json
        body.get("windowHours").asInt() shouldBe 24
        body.get("stale").asBoolean() shouldBe false
        body.get("asOf").asString() shouldBe TestClock.instant().toString()
        body.get("items").size() shouldBe 2
        val first = body.get("items").get(0)
        first.get("rank").asInt() shouldBe 1
        first.get("productId").asLong() shouldBe 101
        first.get("name").asString() shouldBe "상품 101"
        first.get("price").asLong() shouldBe 10_000
        objectMapper.readValue(first.toString(), Map::class.java).keys shouldBe
            setOf("rank", "productId", "name", "price")
        body
            .get("items")
            .get(1)
            .get("productId")
            .asLong() shouldBe 102
    }

    @Test
    fun `limit을 주지 않으면 20개이고 지정하면 그만큼이며 50이 상한이다`() {
        publish((1L..60L).map { productId -> productId to 100L - productId })

        get("/api/v1/catalog/popular").json.get("items").size() shouldBe 20
        get("/api/v1/catalog/popular?limit=5").json.get("items").size() shouldBe 5
        get("/api/v1/catalog/popular?limit=50").json.get("items").size() shouldBe 50
        get("/api/v1/catalog/popular?limit=1")
            .json
            .get("items")
            .get(0)
            .get("productId")
            .asLong() shouldBe 1
    }

    @Test
    fun `limit이 0이거나 50을 넘거나 숫자가 아니면 400이다`() {
        publish(listOf(101L to 5L))

        listOf("0", "51", "-1", "abc", "1.5").forEach { limit ->
            val response = get("/api/v1/catalog/popular?limit=$limit")
            response.status shouldBe 400
            response.json.get("code").asString() shouldBe "BAD_REQUEST"
        }
    }

    @Test
    fun `판매 중이 아니거나 order에 없는 상품은 점수가 높아도 나오지 않는다`() {
        orderStub.product(101, ProductStatus.SUSPENDED)
        orderStub.product(102, ProductStatus.DELETED)
        orderStub.product(104)
        markReady()
        applyOrderEvent(items = listOf(101L to 50L, 102L to 40L, 103L to 30L, 104L to 1L))
        refreshPopularSnapshotService() shouldBe RefreshPopularSnapshotResult.REFRESHED

        get("/api/v1/catalog/popular").json.get("items").values().map { item ->
            item.get("productId").asLong()
        } shouldBe
            listOf(104L)
    }

    @Test
    fun `응답은 공개 캐시 헤더와 ETag를 싣고 같은 ETag로 다시 부르면 304이다`() {
        publish(listOf(101L to 5L))

        val response = get("/api/v1/catalog/popular?limit=3")

        response.status shouldBe 200
        response.header("Cache-Control") shouldBe "max-age=5, public"
        val etag = checkNotNull(response.header("ETag"))
        etag shouldStartWith "\""
        get("/api/v1/catalog/popular?limit=3", "If-None-Match" to etag).status shouldBe 304
        get("/api/v1/catalog/popular?limit=4", "If-None-Match" to etag).status shouldBe 200
    }

    @Test
    fun `서빙 상한이 가까워지면 max-age가 남은 시간만큼 줄고 낡았다고 표시한다`() {
        publish(listOf(101L to 5L))
        TestClock.advance(Duration.ofSeconds(57))

        val response = get("/api/v1/catalog/popular")

        response.status shouldBe 200
        response.json.get("stale").asBoolean() shouldBe true
        response.header("Cache-Control") shouldBe "max-age=3, public"
    }

    @Test
    fun `서빙 상한을 넘으면 낡은 값을 주지 않고 503이다`() {
        publish(listOf(101L to 5L))
        TestClock.advance(Duration.ofSeconds(61))

        val response = get("/api/v1/catalog/popular")

        response.status shouldBe 503
        response.json.get("code").asString() shouldBe "POPULAR_UNAVAILABLE"
    }

    @Test
    fun `스냅샷이 없으면 기다리거나 다른 곳을 읽지 않고 바로 503이다`() {
        val startedAt = System.nanoTime()

        val response = get("/api/v1/catalog/popular")

        response.status shouldBe 503
        response.json.get("code").asString() shouldBe "POPULAR_UNAVAILABLE"
        orderStub.lookupRequests.size shouldBe 0
        (Duration.ofNanos(System.nanoTime() - startedAt) < Duration.ofSeconds(1)) shouldBe true
    }

    @Test
    fun `읽기가 아닌 메서드는 거절한다`() {
        catalogApi.post("/api/v1/catalog/popular").status shouldBe 401
    }

    private fun publish(scores: List<Pair<Long, Long>>) {
        scores.forEach { (productId, _) -> orderStub.product(productId) }
        markReady()
        scores.forEach { (productId, score) -> applyOrderEvent(items = listOf(productId to score)) }
        refreshPopularSnapshotService() shouldBe RefreshPopularSnapshotResult.REFRESHED
        clearLocalCache()
    }

    private fun get(path: String, vararg headers: Pair<String, String>): Response {
        val request = HttpRequest.newBuilder(URI.create(catalogUrl + path)).timeout(Duration.ofSeconds(10)).GET()
        headers.forEach { (name, value) -> request.header(name, value) }
        val response = httpClient.send(request.build(), HttpResponse.BodyHandlers.ofString())
        return Response(response, objectMapper)
    }

    private class Response(private val response: HttpResponse<String>, private val objectMapper: ObjectMapper) {
        val status: Int = response.statusCode()

        val json: JsonNode
            get() {
                return objectMapper.readTree(response.body())
            }

        fun header(name: String): String? {
            return response.headers().firstValue(name).orElse(null)
        }
    }
}
