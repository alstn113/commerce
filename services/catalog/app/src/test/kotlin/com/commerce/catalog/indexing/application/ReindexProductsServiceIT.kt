package com.commerce.catalog.indexing.application

import com.commerce.catalog.CatalogIntegrationTest
import com.commerce.catalog.OrderStub.StubProduct
import com.commerce.catalog.ProductEvents
import com.commerce.catalog.common.application.exception.ProductSourceUnavailableException
import com.commerce.catalog.indexing.application.exception.ReindexAlreadyRunningException
import com.commerce.catalog.indexing.application.exception.ReindexFailedException
import com.commerce.support.eventually
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.opensearch.client.json.JsonData
import org.springframework.beans.factory.annotation.Autowired
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class ReindexProductsServiceIT : CatalogIntegrationTest() {
    @Autowired lateinit var reindexProductsService: ReindexProductsService

    @Test
    fun `전체 재색인은 삭제와 판매중지를 포함한 DB의 모든 상품을 새 인덱스에 넣고 별칭을 바꾼다`() {
        indexProducts(ProductEvents.record(productId = GHOST_PRODUCT_ID, version = 9))
        stubProducts(count = 250)

        val result = reindexProductsService()

        result.indexName shouldBe "products-v2"
        result.previousIndexName shouldBe "products-v1"
        result.scanned shouldBe 250
        productIndex.liveIndexName() shouldBe "products-v2"
        aliasTargets("products") shouldContainExactly listOf("products-v2")
        aliasTargets("products-visible") shouldContainExactly listOf("products-v2")
        countIn("products") shouldBe 250
        countIn("products-visible") shouldBe 150
        existsIn("products", GHOST_PRODUCT_ID) shouldBe false
        versionOf(5) shouldBe 3
        orderStub.scanRequests.size shouldBe 3
        indexNames() shouldContainExactly listOf("products-v1", "products-v2")
    }

    @Test
    fun `별칭을 바꾸는 동안에도 검색은 끊기지 않고 비지 않는다`() {
        val failures = AtomicInteger()
        val emptyAnswers = AtomicInteger()
        val requests = AtomicInteger()
        val running = AtomicBoolean(true)
        stubProducts(count = 2_000, nameOf = { id -> "삼성전자 노트북 $id" })
        indexProducts(
            *(1L..20L)
                .map { id ->
                    ProductEvents.record(productId = id, name = "삼성전자 노트북 $id")
                }.toTypedArray(),
        )
        val searcher = Executors.newSingleThreadExecutor()
        val searching = searcher.submit {
            val path = "/api/v1/catalog/search?q=삼성전자&size=5"
            while (running.get()) {
                val response = catalogApi.get(path)
                requests.incrementAndGet()
                if (response.status != 200) {
                    failures.incrementAndGet()
                } else if ((response.map["items"] as List<*>).isEmpty()) {
                    emptyAnswers.incrementAndGet()
                }
            }
        }

        val result = try {
            reindexProductsService()
        } finally {
            running.set(false)
            searching.get(30, TimeUnit.SECONDS)
            searcher.shutdown()
        }

        result.indexName shouldBe "products-v2"
        (requests.get() > 0) shouldBe true
        failures.get() shouldBe 0
        emptyAnswers.get() shouldBe 0
    }

    @Test
    fun `스캔이 중간에 실패하면 새 인덱스를 지우고 옛 인덱스를 유지하며 소비는 그대로다`() {
        indexProducts(ProductEvents.record(productId = GHOST_PRODUCT_ID, version = 9))
        stubProducts(count = 250)
        orderStub.scanFailsFromPage = 2

        shouldThrow<ProductSourceUnavailableException> { reindexProductsService() }

        productIndex.liveIndexName() shouldBe "products-v1"
        indexNames() shouldContainExactly listOf("products-v1")
        existsIn("products", GHOST_PRODUCT_ID) shouldBe true
        indexerContainers().shouldNotBeEmpty()
        indexerContainers().all { container -> container.isRunning } shouldBe true
        productIndex.buildingIndexes().shouldBeEmpty()
    }

    @Test
    fun `재색인 중에도 소비는 멈추지 않고 같은 순간 하나만 돌며 스캔 중 온 사건은 새 인덱스에도 같은 버전으로 들어간다`() {
        stubProducts(count = 250)
        orderStub.scanGate = CountDownLatch(1)
        val executor = Executors.newSingleThreadExecutor()
        val running = executor.submit<String> { reindexProductsService().indexName }
        orderStub.scanReached.await(30, TimeUnit.SECONDS) shouldBe true

        indexerContainers().shouldNotBeEmpty()
        indexerContainers().all { container -> container.isRunning } shouldBe true
        shouldThrow<ReindexAlreadyRunningException> { reindexProductsService() }
        productIndex.buildingIndexes().size shouldBe 1
        ProductEvents.sendEvent(productId = 5, version = 4, price = 55_555)
        eventually { versionOf(5, "products-v2") shouldBe 4 }
        versionOf(5, "products-v1") shouldBe 4
        orderStub.scanGate!!.countDown()

        running.get(60, TimeUnit.SECONDS) shouldBe "products-v2"
        executor.shutdown()
        indexerContainers().all { container -> container.isRunning } shouldBe true
        productIndex.liveIndexName() shouldBe "products-v2"
        versionOf(5) shouldBe 4
        openSearchClient.indices().existsAlias { request -> request.name("products-reindex-target") }.value() shouldBe
            false
    }

    @Test
    fun `이미 만들어지는 중인 인덱스가 있으면 새 재색인을 거절하고 소비를 건드리지 않는다`() {
        stubProducts(count = 10)
        val building = productIndex.createBuildingIndex()

        shouldThrow<ReindexAlreadyRunningException> { reindexProductsService() }

        productIndex.buildingIndexes().map { index -> index.name } shouldContainExactly listOf(building)
        indexerContainers().all { container -> container.isRunning } shouldBe true
        productIndex.liveIndexName() shouldBe "products-v1"
    }

    @Test
    fun `색인이 거절한 상품이 하나라도 있으면 재색인이 실패하고 옛 인덱스와 소비가 그대로다`() {
        indexProducts(ProductEvents.record(productId = GHOST_PRODUCT_ID, version = 9))
        stubProducts(count = 250)
        orderStub.put(
            StubProduct(productId = 77, name = "상품 77", category = "c".repeat(IMMENSE_TERM_LENGTH), version = 3),
        )

        shouldThrow<ReindexFailedException> { reindexProductsService() }

        productIndex.liveIndexName() shouldBe "products-v1"
        indexNames() shouldContainExactly listOf("products-v1")
        existsIn("products", GHOST_PRODUCT_ID) shouldBe true
        existsIn("products", 78) shouldBe false
        indexerContainers().all { container -> container.isRunning } shouldBe true
        productIndex.buildingIndexes().shouldBeEmpty()
    }

    @Test
    fun `세대 이름 형식이 아닌 인덱스는 정리에서 지우지도 세대 번호로 세지도 않는다`() {
        val bystanders = listOf("products-v-backup", "products-v2x", "products-v99999999999")
        bystanders.forEach { name -> openSearchClient.indices().create { request -> request.index(name) } }
        stubProducts(count = 10)

        val first = reindexProductsService()
        val second = reindexProductsService()

        first.indexName shouldBe "products-v2"
        second.indexName shouldBe "products-v3"
        indexNames() shouldContainExactlyInAnyOrder bystanders + listOf("products-v2", "products-v3")
    }

    @Test
    fun `별칭 이름과 같은 실제 인덱스가 있으면 새 인덱스를 만들기 전에 재색인을 거절한다`() {
        deleteAllIndices()
        openSearchClient.indices().create { request -> request.index("products") }
        stubProducts(count = 10)

        shouldThrow<ReindexFailedException> { reindexProductsService() }

        indexNames().shouldBeEmpty()
        orderStub.scanRequests.shouldBeEmpty()
        indexerContainers().all { container -> container.isRunning } shouldBe true
    }

    private fun stubProducts(count: Int, nameOf: (Long) -> String = { id -> "상품 $id" }) {
        (1L..count.toLong()).forEach { id ->
            val status = when {
                id <= SOLD_UNTIL -> "ON_SALE"
                id <= SUSPENDED_UNTIL -> "SUSPENDED"
                else -> "DELETED"
            }
            orderStub.put(StubProduct(productId = id, name = nameOf(id), status = status, version = 3))
        }
    }

    private fun aliasTargets(alias: String): List<String> {
        return openSearchClient
            .indices()
            .getAlias { request -> request.name(alias) }
            .result()
            .keys
            .toList()
    }

    private fun indexNames(): List<String> {
        return openSearchClient
            .indices()
            .get { request -> request.index("products-v*") }
            .result()
            .keys
            .sorted()
    }

    private fun countIn(alias: String): Long {
        refreshProducts()
        return openSearchClient.count { request -> request.index(alias) }.count()
    }

    private fun existsIn(alias: String, productId: Long): Boolean {
        return openSearchClient.exists { request -> request.index(alias).id(productId.toString()) }.value()
    }

    private fun versionOf(productId: Long, index: String = "products"): Long {
        val response = openSearchClient
            .get({ request -> request.index(index).id(productId.toString()) }, JsonData::class.java)
        return if (response.found()) checkNotNull(response.version()) else 0
    }

    companion object {
        private const val GHOST_PRODUCT_ID = 9_999L
        private const val SOLD_UNTIL = 150L
        private const val SUSPENDED_UNTIL = 200L
        private const val IMMENSE_TERM_LENGTH = 40_000
    }
}
