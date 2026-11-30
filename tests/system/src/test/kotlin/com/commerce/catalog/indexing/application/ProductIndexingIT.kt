package com.commerce.catalog.indexing.application

import com.commerce.catalog.indexing.domain.ProductEventTopics
import com.commerce.system.support.AbstractCatalogIntegrationTest
import com.commerce.system.support.CatalogEnv
import com.commerce.system.support.Env
import com.commerce.system.support.MessageSignature
import com.commerce.system.support.ProductEvents
import com.commerce.system.support.TopicReader
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.longs.shouldBeGreaterThan
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.apache.kafka.clients.admin.AdminClient
import org.apache.kafka.clients.admin.OffsetSpec
import org.apache.kafka.common.TopicPartition
import org.junit.jupiter.api.Test
import org.opensearch.client.json.JsonData
import org.opensearch.client.opensearch._types.OpenSearchException
import org.opensearch.client.opensearch._types.VersionType
import org.springframework.beans.factory.annotation.Autowired
import java.time.Duration

class ProductIndexingIT : AbstractCatalogIntegrationTest() {
    @Test
    fun `같은 상품 사건을 두 번 색인해도 문서는 한 번 색인한 것과 같다`() {
        val event = ProductEvents.record(productId = 1, version = 4, price = 4_000)

        val first = indexProducts(event)
        val second = indexProducts(event)

        first.indexed shouldBe 1
        second.indexed shouldBe 0
        second.stale shouldBe 1
        versionOf(1) shouldBe 4
        priceOf(1) shouldBe 4_000
    }

    @Test
    fun `버전이 낮은 사건이 늦게 와도 높은 버전 문서를 덮지 않는다`() {
        indexProducts(ProductEvents.record(productId = 1, version = 3, price = 3_000))

        val late = indexProducts(ProductEvents.record(productId = 1, version = 2, price = 2_000))

        late.stale shouldBe 1
        versionOf(1) shouldBe 3
        priceOf(1) shouldBe 3_000
    }

    @Test
    fun `같은 배치의 낮은 버전은 병합으로 버려지고 가장 높은 버전만 색인된다`() {
        val result = indexProducts(
            ProductEvents.record(productId = 1, version = 1, price = 1_000),
            ProductEvents.record(productId = 1, version = 3, price = 3_000),
            ProductEvents.record(productId = 1, version = 2, price = 2_000),
        )

        result.coalesced shouldBe 2
        result.indexed shouldBe 1
        priceOf(1) shouldBe 3_000
    }

    @Test
    fun `하드 삭제한 문서는 gc_deletes가 지나면 낮은 버전 사건이 되살리지만 소프트 삭제한 문서는 되살리지 못한다`() {
        openSearchClient.indices().putSettings { request ->
            request.index("products").settings { settings -> settings.gcDeletes { time -> time.time("1s") } }
        }
        indexProducts(
            ProductEvents.record(productId = 10, version = 5),
            ProductEvents.record(productId = 11, version = 5),
        )
        openSearchClient.delete { request ->
            request.index("products").id("10").version(6).versionType(VersionType.External)
        }
        indexProducts(ProductEvents.record(productId = 11, version = 6, status = "DELETED"))

        eventually {
            refreshProducts()
            indexProducts(ProductEvents.record(productId = 10, version = 4)).indexed shouldBe 1
        }
        val lateUpdate = indexProducts(ProductEvents.record(productId = 11, version = 4, status = "ON_SALE"))

        lateUpdate.stale shouldBe 1
        versionOf(11) shouldBe 6
        idsIn("products-visible") shouldBe listOf("10")
        idsIn("products") shouldBe listOf("10", "11")
    }

    @Test
    fun `Kafka로 온 상품 사건이 색인되고 알 수 없는 필드가 있어도 읽으며 모르는 status는 검색에 보이지 않는다`() {
        val withExtraFields = ProductEvents
            .json(productId = 21, version = 2, price = 21_000)
            .replace("\"data\":{", "\"data\":{\"stock\":9,")
            .replace("{\"schemaVersion\"", "{\"extra\":\"ignored\",\"schemaVersion\"")
        ProductEvents.send(key = "21", value = withExtraFields)
        ProductEvents.sendEvent(productId = 22, version = 1, status = "ALIEN")

        eventually {
            refreshProducts()
            idsIn("products") shouldBe listOf("21", "22")
        }
        idsIn("products-visible") shouldBe listOf("21")
        priceOf(21) shouldBe 21_000
    }

    @Test
    fun `옵션 SKU 목록이 실린 서명된 신형 사건은 대표가로 색인되고 늦게 온 구형 사건은 낮은 버전이라 덮지 못한다`() {
        val current = fixture("PRODUCT_UPDATED")
        ProductEvents.send(key = "42", value = current)
        eventually {
            refreshProducts()
            idsIn("products") shouldBe listOf("42")
        }
        priceOf(42) shouldBe 299_000
        versionOf(42) shouldBe 7

        val lateLegacy = fixture("PRODUCT_UPDATED", legacy = true)
            .replace("\"version\":7", "\"version\":5")
            .replace("\"price\":299000", "\"price\":1000")
        ProductEvents.send(key = "42", value = lateLegacy)
        ProductEvents.sendEvent(productId = 43, version = 1)
        eventually {
            refreshProducts()
            idsIn("products") shouldBe listOf("42", "43")
        }

        priceOf(42) shouldBe 299_000
        versionOf(42) shouldBe 7
    }

    @Test
    fun `서명이 틀리거나 범위를 벗어나거나 읽을 수 없거나 지원하지 않는 버전인 사건은 DLT로 가고 같은 배치의 정상 사건은 색인된다`() {
        TopicReader(ProductEventTopics.PRODUCT_EVENTS_DEAD_LETTER).use { deadLetters ->
            val tooHigh = 9_007_199_254_740_992L
            ProductEvents.send(
                key = "31",
                value = ProductEvents.json(productId = 31),
                signature = MessageSignature.of("wrong-secret", ProductEventTopics.PRODUCT_EVENTS, "31", "x"),
            )
            ProductEvents.sendEvent(productId = 32, version = tooHigh)
            ProductEvents.send(key = "33", value = "{not-json")
            ProductEvents.send(key = "34", value = ProductEvents.json(productId = 34), signature = null)
            ProductEvents.send(key = "99", value = ProductEvents.json(productId = 35))
            ProductEvents.send(key = "37", value = ProductEvents.json(productId = 37, schemaVersion = 2))
            ProductEvents.sendEvent(productId = 36, version = 1)

            listOf("31", "32", "33", "34", "99", "37").forEach { key ->
                deadLetters.recordsOf(key, 1) shouldHaveSize 1
            }
            eventually {
                refreshProducts()
                idsIn("products") shouldBe listOf("36")
            }
            val reason = deadLetters.recordsOf("32", 1).single().headers().lastHeader(ProductEventTopics.REASON_HEADER)
            reason.shouldNotBeNull()
        }
    }

    @Test
    fun `order가 받는 가장 큰 가격도 DLT로 보내지 않고 색인한다`() {
        val beyondOldLimit = 1_000_000_000_001L
        ProductEvents.sendEvent(productId = 61, version = 1, price = beyondOldLimit)
        ProductEvents.sendEvent(productId = 62, version = 1, price = Long.MAX_VALUE)

        eventually {
            refreshProducts()
            idsIn("products") shouldBe listOf("61", "62")
        }
        priceOf(61) shouldBe beyondOldLimit
        priceOf(62) shouldBe Long.MAX_VALUE
    }

    @Test
    fun `소비자를 멈췄다 재개하면 멈춘 동안의 변경이 색인된다`() {
        ProductEvents.sendEvent(productId = 41, version = 1)
        eventually {
            refreshProducts()
            idsIn("products") shouldContain "41"
        }
        val containers = indexerContainers()
        containers.forEach { container -> container.stop() }
        try {
            ProductEvents.sendEvent(productId = 42, version = 1)

            consumerLag() shouldBeGreaterThan 0
        } finally {
            containers.forEach { container -> container.start() }
        }

        eventually {
            refreshProducts()
            idsIn("products") shouldBe listOf("41", "42")
        }
    }

    @Test
    fun `OpenSearch가 멈춘 동안 온 사건은 복구된 뒤 색인으로 따라잡는다`() {
        ProductEvents.sendEvent(productId = 51, version = 1)
        eventually {
            refreshProducts()
            idsIn("products") shouldContain "51"
        }
        val openSearch = CatalogEnv.opensearch
        openSearch.dockerClient.pauseContainerCmd(openSearch.containerId).exec()
        try {
            ProductEvents.sendEvent(productId = 52, version = 1)
            ProductEvents.sendEvent(productId = 52, version = 2, price = 52_000)
        } finally {
            openSearch.dockerClient.unpauseContainerCmd(openSearch.containerId).exec()
        }

        eventually(timeout = Duration.ofSeconds(90)) {
            refreshProducts()
            versionOrNull(52) shouldBe 2
        }
        priceOf(52) shouldBe 52_000
    }

    private fun fixture(type: String, legacy: Boolean = false): String {
        val directory = if (legacy) "legacy/" else ""
        return checkNotNull(javaClass.getResource("/contracts/product-events/v1/$directory$type.json")).readText()
    }

    private fun versionOf(productId: Long): Long {
        return openSearchClient
            .get({ request -> request.index("products").id(productId.toString()) }, JsonData::class.java)
            .version()!!
    }

    private fun versionOrNull(productId: Long): Long? {
        try {
            return openSearchClient
                .get({ request -> request.index("products").id(productId.toString()) }, JsonData::class.java)
                .version()
        } catch (ignored: OpenSearchException) {
            return null
        }
    }

    private fun priceOf(productId: Long): Long {
        val source = openSearchClient
            .get({ request -> request.index("products").id(productId.toString()) }, JsonData::class.java)
            .source()!!
        return source.toJson().asJsonObject().getJsonNumber("price").longValue()
    }

    private fun idsIn(alias: String): List<String> {
        return openSearchClient
            .search(
                { request -> request.index(alias).ignoreUnavailable(true).size(SEARCH_SIZE) },
                JsonData::class.java,
            )
            .hits()
            .hits()
            .map { hit -> hit.id()!! }
            .sorted()
    }

    private fun consumerLag(): Long {
        AdminClient.create(mapOf<String, Any>("bootstrap.servers" to Env.kafka.bootstrapServers)).use { admin ->
            val committed = admin.listConsumerGroupOffsets(
                CatalogEnv.indexingGroup,
            ).partitionsToOffsetAndMetadata().get()
            val partitions = admin
                .describeTopics(listOf(ProductEventTopics.PRODUCT_EVENTS))
                .allTopicNames()
                .get()
                .getValue(ProductEventTopics.PRODUCT_EVENTS)
                .partitions()
                .map { info -> TopicPartition(ProductEventTopics.PRODUCT_EVENTS, info.partition()) }
            val ends = admin
                .listOffsets(partitions.associateWith { OffsetSpec.latest() })
                .all()
                .get()
            return partitions.sumOf { partition ->
                ends.getValue(partition).offset() - (committed[partition]?.offset() ?: 0L)
            }
        }
    }

    companion object {
        private const val SEARCH_SIZE = 50
    }
}
