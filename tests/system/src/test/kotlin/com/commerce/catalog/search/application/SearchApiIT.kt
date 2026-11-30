package com.commerce.catalog.search.application

import com.commerce.system.support.AbstractCatalogIntegrationTest
import com.commerce.system.support.CatalogEnv
import com.commerce.system.support.OrderProductStub.StubProduct
import com.commerce.system.support.ProductEvents
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.time.Duration
import java.time.Instant
import java.util.Base64

class SearchApiIT : AbstractCatalogIntegrationTest() {
    @Autowired lateinit var circuitBreakerRegistry: CircuitBreakerRegistry

    private val orderProducts = CatalogEnv.orderProducts

    @BeforeEach
    fun resetCircuits() {
        circuitBreakerRegistry.allCircuitBreakers.forEach { circuitBreaker -> circuitBreaker.reset() }
    }

    @Test
    fun `색인이 늦어도 DB에서 품절·판매중지·삭제이거나 없는 상품은 검색 응답에서 빠진다`() {
        val names = (1L..5L).associateWith { id -> "삼성전자 노트북 $id" }
        indexProducts(*names.map { (id, name) -> ProductEvents.record(productId = id, name = name) }.toTypedArray())
        orderProducts.put(StubProduct(productId = 1, name = names.getValue(1)))
        orderProducts.put(StubProduct(productId = 2, name = names.getValue(2), stock = 0))
        orderProducts.put(StubProduct(productId = 3, name = names.getValue(3), status = "SUSPENDED"))
        orderProducts.put(StubProduct(productId = 4, name = names.getValue(4), status = "DELETED"))

        val body = search("q=삼성전자")

        body.itemIds() shouldContainExactly listOf(1L)
        body["confirmation"] shouldBe "CONFIRMED"
        body["source"] shouldBe "SEARCH"
        body["degraded"] shouldBe false
    }

    @Test
    fun `응답의 가격은 색인 가격이 아니라 DB 가격이고 DB 가격이 범위를 벗어난 상품은 뺀다`() {
        indexProducts(
            ProductEvents.record(productId = 1, name = "삼성전자 노트북", price = 10_000),
            ProductEvents.record(productId = 2, name = "삼성전자 노트북 프로", price = 10_000),
        )
        orderProducts.put(StubProduct(productId = 1, name = "삼성전자 노트북", price = 25_000))
        orderProducts.put(StubProduct(productId = 2, name = "삼성전자 노트북 프로", price = 15_000))

        val all = search("q=삼성전자")
        val limited = search("q=삼성전자&maxPrice=20000")

        all.items().associate { item -> item["productId"] to item["price"] } shouldBe
            mapOf<Any?, Any?>(1 to 25_000, 2 to 15_000)
        all.items().all { item -> item["priceVerified"] == true && item["verified"] == true } shouldBe true
        limited.itemIds() shouldContainExactly listOf(2L)
    }

    @Test
    fun `order 재확인이 실패하거나 느리면 후보를 색인 값 그대로 verified false로 응답한다`() {
        indexProducts(ProductEvents.record(productId = 1, name = "삼성전자 노트북", price = 10_000))
        orderProducts.put(StubProduct(productId = 1, name = "삼성전자 노트북", price = 25_000))

        orderProducts.lookupStatus = 500
        val failed = search("q=삼성전자")
        orderProducts.lookupStatus = 200
        orderProducts.lookupDelayMillis = 2_000
        val slow = search("q=삼성전자")

        listOf(failed, slow).forEach { body ->
            body["confirmation"] shouldBe "UNAVAILABLE"
            body.itemIds() shouldContainExactly listOf(1L)
            body.items().single()["verified"] shouldBe false
            body.items().single()["priceVerified"] shouldBe false
            body.items().single()["soldOut"] shouldBe null
            body.items().single()["price"] shouldBe 10_000
        }
    }

    @Test
    fun `커서로 다음 쪽을 이어 받으면 정렬마다 중복과 누락 없이 전부 읽는다`() {
        val events = (1L..7L).map { id ->
            ProductEvents.record(productId = id, name = "삼성전자 노트북 $id", price = 1_000 + (id % 3) * 1_000)
        }
        indexProducts(*events.toTypedArray())
        events.forEach { event ->
            orderProducts.put(
                StubProduct(
                    productId = event.document.productId,
                    name = event.document.name,
                    price = event.document.price,
                ),
            )
        }

        listOf("NEWEST", "PRICE_ASC", "PRICE_DESC", "RELEVANCE").forEach { sort ->
            val collected = mutableListOf<Long>()
            var cursor: String? = null
            do {
                val query = "q=삼성전자&size=3&sort=$sort" + (cursor?.let { value -> "&cursor=$value" } ?: "")
                val body = search(query)
                collected += body.itemIds()
                cursor = body["nextCursor"] as String?
            } while (cursor != null)

            collected.sorted() shouldBe (1L..7L).toList()
            collected.toSet() shouldHaveSize 7
        }
    }

    @Test
    fun `가격순 첫 쪽은 가격 오름차순이고 키워드 없이 필터만 줘도 둘러볼 수 있다`() {
        val events = listOf(
            ProductEvents.record(productId = 1, name = "무선 이어폰", category = "cat-001", price = 30_000),
            ProductEvents.record(productId = 2, name = "무선 마우스", category = "cat-001", price = 10_000),
            ProductEvents.record(productId = 3, name = "무선 키보드", category = "cat-002", price = 20_000),
        )
        indexProducts(*events.toTypedArray())
        events.forEach { event ->
            orderProducts.put(
                StubProduct(
                    productId = event.document.productId,
                    name = event.document.name,
                    category = event.document.category,
                    price = event.document.price,
                ),
            )
        }

        search("q=무선&sort=PRICE_ASC").itemIds() shouldContainExactly listOf(2L, 3L, 1L)
        val browse = search("category=cat-001&minPrice=15000")

        browse.itemIds() shouldContainExactly listOf(1L)
        browse["appliedSort"] shouldBe "NEWEST"
    }

    @Test
    fun `검색어에 질의 DSL이나 연산자 문자가 있어도 문자 그대로 검색되어 다른 문서를 끌어오지 않는다`() {
        val events = listOf(
            ProductEvents.record(productId = 1, name = "삼성전자 노트북"),
            ProductEvents.record(productId = 2, name = "삼성전자 모니터"),
        )
        indexProducts(*events.toTypedArray())
        events.forEach { event ->
            orderProducts.put(StubProduct(productId = event.document.productId, name = event.document.name))
        }

        listOf("*:*", "삼성전자 OR 모니터", "name:*", "_exists_:name").forEach { injected ->
            val response = catalogApi.get("/api/v1/catalog/search?q=$injected")

            response.status shouldBe 200
            response.map.items().shouldBeEmpty()
        }
        search("q=삼성전자 노트북").itemIds() shouldContainExactly listOf(1L)
    }

    @Test
    fun `색인한 사건의 시각으로 색인 지연 초를 응답에 싣는다`() {
        indexProducts(
            ProductEvents.record(productId = 1, name = "삼성전자 노트북", occurredAt = Instant.now().minusSeconds(40)),
        )
        orderProducts.put(StubProduct(productId = 1, name = "삼성전자 노트북"))

        eventually(timeout = Duration.ofSeconds(15)) {
            val lag = search("q=삼성전자")["indexLagSeconds"] as Number?
            (lag != null && lag.toLong() in 40L..90L) shouldBe true
        }
    }

    @Test
    fun `OpenSearch가 멈추면 DB 폴백으로 degraded 표시를 하고 복구되면 다시 검색으로 응답한다`() {
        val events = (1L..4L).map { id -> ProductEvents.record(productId = id, name = "삼성전자 노트북 $id") }
        indexProducts(*events.toTypedArray())
        events.forEach { event ->
            orderProducts.put(StubProduct(productId = event.document.productId, name = event.document.name))
        }
        val first = search("q=삼성전자&size=2")
        val searchCursor = first["nextCursor"] as String
        val openSearch = CatalogEnv.opensearch
        openSearch.dockerClient.pauseContainerCmd(openSearch.containerId).exec()
        try {
            val degraded = search("q=삼성전자&size=2")
            val rejected = catalogApi.get("/api/v1/catalog/search?q=삼성전자&size=2&cursor=$searchCursor")
            val tooShort = search("q=삼")

            degraded["source"] shouldBe "DATABASE"
            degraded["degraded"] shouldBe true
            degraded["appliedSort"] shouldBe "NEWEST"
            degraded["fallbackReason"] shouldNotBe null
            degraded.itemIds() shouldContainExactly listOf(4L, 3L)
            degraded.items().all { item -> item["verified"] == true } shouldBe true
            rejected.status shouldBe 400
            rejected.map["code"] shouldBe "INVALID_CURSOR"
            tooShort.itemIds().shouldBeEmpty()
            tooShort["notice"] shouldBe "QUERY_TOO_SHORT_FOR_FALLBACK"
            val fallbackCursor = degraded["nextCursor"] as String
            search("q=삼성전자&size=2&cursor=$fallbackCursor").itemIds() shouldContainExactly listOf(2L, 1L)
        } finally {
            openSearch.dockerClient.unpauseContainerCmd(openSearch.containerId).exec()
        }

        eventually(timeout = Duration.ofSeconds(60)) {
            val recovered = search("q=삼성전자&size=2")
            recovered["source"] shouldBe "SEARCH"
            recovered["degraded"] shouldBe false
        }
    }

    @Test
    fun `서버가 발급하지 않은 DB 커서는 OpenSearch가 정상이어도 400이고 order 검색 API를 부르지 않는다`() {
        val events = (1L..4L).map { id -> ProductEvents.record(productId = id, name = "삼성전자 노트북 $id") }
        indexProducts(*events.toTypedArray())
        events.forEach { event ->
            orderProducts.put(StubProduct(productId = event.document.productId, name = event.document.name))
        }
        val issued = search("q=삼성전자&size=2")["nextCursor"] as String
        val payload = String(Base64.getUrlDecoder().decode(issued.substringBefore('.')), Charsets.UTF_8)
        val forgedPayload = Base64
            .getUrlEncoder()
            .withoutPadding()
            .encodeToString(payload.replaceFirst("SEARCH", "DATABASE").toByteArray(Charsets.UTF_8))

        listOf(forgedPayload, "$forgedPayload.${issued.substringAfter('.')}").forEach { forged ->
            val response = catalogApi.get("/api/v1/catalog/search?q=삼성전자&size=2&cursor=$forged")

            response.status shouldBe 400
            response.map["code"] shouldBe "INVALID_CURSOR"
        }
        orderProducts.searchRequests.shouldBeEmpty()
        search("q=삼성전자&size=2&cursor=$issued").itemIds() shouldHaveSize 2
    }

    @Test
    fun `OpenSearch도 DB 폴백도 못 쓰면 검색 불가 503과 재시도 안내를 준다`() {
        orderProducts.searchStatus = 500
        val openSearch = CatalogEnv.opensearch
        openSearch.dockerClient.pauseContainerCmd(openSearch.containerId).exec()
        try {
            val response = catalogApi.get("/api/v1/catalog/search?q=삼성전자")

            response.status shouldBe 503
            response.map["code"] shouldBe "SEARCH_UNAVAILABLE"
        } finally {
            openSearch.dockerClient.unpauseContainerCmd(openSearch.containerId).exec()
        }
    }

    private fun search(query: String): Map<String, Any?> {
        val response = catalogApi.get("/api/v1/catalog/search?$query")
        response.status shouldBe 200
        return response.map
    }

    @Suppress("UNCHECKED_CAST")
    private fun Map<String, Any?>.items(): List<Map<String, Any?>> {
        return this["items"] as List<Map<String, Any?>>
    }

    private fun Map<String, Any?>.itemIds(): List<Long> {
        return items().map { item -> (item["productId"] as Number).toLong() }
    }
}
