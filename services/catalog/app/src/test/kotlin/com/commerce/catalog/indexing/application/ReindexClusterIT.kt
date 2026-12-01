package com.commerce.catalog.indexing.application

import com.commerce.catalog.CatalogApplication
import com.commerce.catalog.CatalogIntegrationTest
import com.commerce.catalog.OrderStub.StubProduct
import com.commerce.catalog.ProductEvents
import com.commerce.support.Containers
import com.commerce.support.InternalService
import com.commerce.support.consistently
import com.commerce.support.eventually
import com.commerce.support.valkeyCli
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import org.junit.jupiter.api.Test
import org.opensearch.client.json.JsonData
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.context.ConfigurableApplicationContext
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class ReindexClusterIT : CatalogIntegrationTest() {
    @Test
    fun `다른 worker가 스캔 중 소비한 변경은 이미 스캔한 상품도 아직 안 한 상품도 새 인덱스에 최신 버전으로 들어간다`() {
        stubProducts(count = 250)
        orderStub.scanGate = CountDownLatch(1)
        orderStub.scanGateFromRequest = SECOND_PAGE

        startReindexWorker(interval = "1h").use {
            orderStub.scanReached.await(GATE_TIMEOUT_SECONDS, TimeUnit.SECONDS) shouldBe true
            indexerContainers().all { container -> container.isRunning } shouldBe true
            ProductEvents.sendEvent(productId = SCANNED_PRODUCT_ID, version = 4, price = 55_555)
            ProductEvents.sendEvent(productId = UNSCANNED_PRODUCT_ID, version = 4, price = 77_777)
            ProductEvents.sendEvent(productId = NEW_PRODUCT_ID, version = 1)
            orderStub.put(StubProduct(productId = UNSCANNED_PRODUCT_ID, name = "상품 150", version = 4, price = 77_777))

            eventually {
                versionIn("products-v2", SCANNED_PRODUCT_ID) shouldBe 4
                versionIn("products-v2", UNSCANNED_PRODUCT_ID) shouldBe 4
                versionIn("products-v2", NEW_PRODUCT_ID) shouldBe 1
            }
            versionIn("products-v1", SCANNED_PRODUCT_ID) shouldBe 4
            orderStub.scanGate!!.countDown()

            eventually { productIndex.liveIndexName() shouldBe "products-v2" }
            versionIn("products", SCANNED_PRODUCT_ID) shouldBe 4
            versionIn("products", UNSCANNED_PRODUCT_ID) shouldBe 4
            versionIn("products", NEW_PRODUCT_ID) shouldBe 1
            versionIn("products", 1) shouldBe 3
            openSearchClient.count { request -> request.index("products") }.count() shouldBe 251
        }
    }

    @Test
    fun `worker 둘이 동시에 전체 재색인을 시도해도 한 worker만 돌고 임대는 끝나면 풀린다`() {
        stubProducts(count = 250)
        orderStub.scanGate = CountDownLatch(1)
        orderStub.scanGateFromRequest = SECOND_PAGE

        // 왜: 둘째 worker의 첫 시도는 첫째가 잠금을 쥔 동안이라 건너뜀을 보이고, 주기를 길게 둬 끝난 뒤 다음 회차가 돌아 v3이 생기지 않게 함
        startReindexWorker(interval = "30s").use {
            startReindexWorker(interval = "30s").use {
                orderStub.scanReached.await(GATE_TIMEOUT_SECONDS, TimeUnit.SECONDS) shouldBe true
                rankingRedis.valkeyCli("KEYS", "*") shouldContain "catalog-job:reindex"
                consistently(durationMillis = OBSERVATION_MILLIS) {
                    orderStub.scanRequests.size shouldBe SECOND_PAGE
                    productIndex.buildingIndexes().size shouldBe 1
                }
                orderStub.scanGate!!.countDown()

                eventually { productIndex.liveIndexName() shouldBe "products-v2" }
                eventually { rankingRedis.valkeyCli("KEYS", "*") shouldNotContain "catalog-job:reindex" }
                indexNames() shouldContainExactly listOf("products-v1", "products-v2")
                orderStub.scanRequests.size shouldBe THREE_PAGES
            }
        }
    }

    private fun stubProducts(count: Int) {
        (1L..count.toLong()).forEach { id ->
            orderStub.put(StubProduct(productId = id, name = "상품 $id", version = 3))
        }
    }

    private fun versionIn(index: String, productId: Long): Long {
        val response = openSearchClient
            .get({ request -> request.index(index).id(productId.toString()) }, JsonData::class.java)
        return if (response.found()) checkNotNull(response.version()) else 0
    }

    private fun indexNames(): List<String> {
        return openSearchClient
            .indices()
            .get { request -> request.index("products-v*") }
            .result()
            .keys
            .sorted()
    }

    private fun startReindexWorker(interval: String): ConfigurableApplicationContext {
        val redisPort = rankingRedis.getMappedPort(Containers.VALKEY_PORT)
        return SpringApplicationBuilder(CatalogApplication::class.java)
            .profiles("test")
            .run(
                "--server.port=0",
                "--commerce.jobs-enabled=true",
                "--commerce.internal-service-token=${InternalService.TOKEN}",
                "--catalog.opensearch.uri=${Containers.openSearchUrl}",
                "--catalog.order.base-url=${orderStub.url}",
                "--catalog.order.scan-timeout=${GATE_TIMEOUT_SECONDS}s",
                "--catalog.indexing.auto-startup=false",
                "--catalog.indexing.bootstrap-reindex=false",
                "--catalog.indexing.scheduled-reindex-enabled=true",
                "--catalog.indexing.scheduled-reindex-initial-delay=0s",
                "--catalog.indexing.scheduled-reindex-interval=$interval",
                "--spring.kafka.bootstrap-servers=${Containers.kafka.bootstrapServers}",
                "--spring.data.redis.host=${rankingRedis.host}",
                "--spring.data.redis.port=$redisPort",
                "--catalog.ranking.consumer-group=catalog-ranking-reindex-${UUID.randomUUID()}",
                "--catalog.ranking.order.base-url=${orderStub.url}",
                "--catalog.ranking.rebuild-check-interval=1h",
            )
    }

    companion object {
        private const val SECOND_PAGE = 2
        private const val THREE_PAGES = 3
        private const val SCANNED_PRODUCT_ID = 5L
        private const val UNSCANNED_PRODUCT_ID = 150L
        private const val NEW_PRODUCT_ID = 300L
        private const val GATE_TIMEOUT_SECONDS = 30L
        private const val OBSERVATION_MILLIS = 1_000L
    }
}
