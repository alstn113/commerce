package com.commerce.catalog

import com.commerce.catalog.config.InternalServiceAuthorizationManager.Companion.INTERNAL_SERVICE_TOKEN_HEADER
import com.commerce.catalog.indexing.application.IndexProductEventsService
import com.commerce.catalog.indexing.application.ProductIndex
import com.commerce.catalog.indexing.application.dto.IndexProductEventsCommand
import com.commerce.catalog.indexing.application.dto.IndexProductEventsResult
import com.commerce.catalog.indexing.domain.ProductEventRecord
import com.commerce.catalog.indexing.domain.ProductEventTopics
import com.commerce.catalog.ranking.application.ApplyOrderEventService
import com.commerce.catalog.ranking.application.GetPopularProductsService
import com.commerce.catalog.ranking.application.RankingPolicy
import com.commerce.catalog.ranking.application.RebuildRankingService
import com.commerce.catalog.ranking.application.RefreshPopularSnapshotService
import com.commerce.catalog.ranking.application.dto.ApplyOrderEventCommand
import com.commerce.catalog.ranking.application.dto.RebuildRankingCommand
import com.commerce.catalog.ranking.application.dto.RebuildRankingResult
import com.commerce.catalog.ranking.domain.ApplyOutcome
import com.commerce.catalog.ranking.domain.SaleDirection
import com.commerce.catalog.ranking.domain.SoldItem
import com.commerce.catalog.ranking.infra.cache.LocalCachedPopularSnapshotAdapter
import com.commerce.catalog.ranking.infra.redis.RankingKeys
import com.commerce.catalog.ranking.presentation.consumer.OrderEventListener
import com.commerce.support.ApiContract
import com.commerce.support.Containers
import com.commerce.support.Http
import com.commerce.support.InternalService
import com.commerce.support.KafkaSupport
import com.commerce.support.TestClock
import com.commerce.support.TestClockInitializer
import com.commerce.support.TopicReader
import com.commerce.support.valkeyCli
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.BeforeEach
import org.opensearch.client.json.JsonData
import org.opensearch.client.opensearch.OpenSearchClient
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.ApplicationContext
import org.springframework.core.env.Environment
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.kafka.config.KafkaListenerEndpointRegistry
import org.springframework.kafka.listener.MessageListenerContainer
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.ContextConfiguration
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.testcontainers.containers.GenericContainer
import java.time.Instant
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@SpringBootTest(
    classes = [CatalogApplication::class],
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = [
        "commerce.jobs-enabled=false",
        "catalog.ranking.popular.local-ttl=100ms",
    ],
)
@ActiveProfiles("test")
@ContextConfiguration(initializers = [TestClockInitializer::class])
abstract class CatalogIntegrationTest {
    @Autowired lateinit var applicationContext: ApplicationContext

    @Autowired lateinit var environment: Environment

    @Autowired lateinit var openSearchClient: OpenSearchClient

    @Autowired lateinit var kafkaListenerEndpointRegistry: KafkaListenerEndpointRegistry

    @Autowired lateinit var indexProductEventsService: IndexProductEventsService

    @Autowired lateinit var productIndex: ProductIndex

    @Autowired lateinit var stringRedisTemplate: StringRedisTemplate

    @Autowired lateinit var circuitBreakerRegistry: CircuitBreakerRegistry

    @Autowired lateinit var localCachedPopularSnapshotAdapter: LocalCachedPopularSnapshotAdapter

    @Autowired lateinit var applyOrderEventService: ApplyOrderEventService

    @Autowired lateinit var getPopularProductsService: GetPopularProductsService

    @Autowired lateinit var refreshPopularSnapshotService: RefreshPopularSnapshotService

    @Autowired lateinit var rebuildRankingService: RebuildRankingService

    @Autowired lateinit var rankingPolicy: RankingPolicy

    val catalogUrl: String
        get() {
            return "http://localhost:${environment.getProperty("local.server.port")}"
        }

    val catalogApi by lazy { Http(contract = ApiContract.of("catalog")) { catalogUrl } }

    val catalogInternalApi by lazy {
        catalogApi.withHeader(INTERNAL_SERVICE_TOKEN_HEADER, InternalService.TOKEN)
    }

    @BeforeEach
    fun clean() {
        KafkaSupport.awaitAssignedPartitions(kafkaListenerEndpointRegistry, ASSIGNED_PARTITIONS)
        deleteAllIndices()
        rankingRedis.valkeyCli("FLUSHALL")
        orderStub.reset()
        TestClock.reset()
        localCachedPopularSnapshotAdapter.clear()
        circuitBreakerRegistry.allCircuitBreakers.forEach { circuitBreaker -> circuitBreaker.reset() }
        createLiveIndex()
    }

    fun deleteAllIndices() {
        val indexNames = openSearchClient
            .indices()
            .get { request -> request.index("*") }
            .result()
            .keys
            .filter { indexName -> !indexName.startsWith(".") }
        if (indexNames.isNotEmpty()) {
            openSearchClient.indices().delete { request -> request.index(indexNames) }
        }
    }

    fun createLiveIndex() {
        productIndex.swapLiveIndex(productIndex.createBuildingIndex())
    }

    fun indexProducts(vararg events: ProductEventRecord): IndexProductEventsResult {
        val result =
            indexProductEventsService(IndexProductEventsCommand(events = events.toList(), rejected = emptyList()))
        refreshProducts()
        return result
    }

    fun stubProducts(
        count: Int,
        nameOf: (Long) -> String = { id -> "상품 $id" },
        statusOf: (Long) -> String = { _ -> "ON_SALE" },
    ) {
        (1L..count.toLong()).forEach { id ->
            orderStub.put(OrderStub.StubProduct(productId = id, name = nameOf(id), status = statusOf(id), version = 3))
        }
    }

    fun indexNames(pattern: String = "products-v*"): List<String> {
        return openSearchClient
            .indices()
            .get { request -> request.index(pattern).ignoreUnavailable(true).allowNoIndices(true) }
            .result()
            .keys
            .sorted()
    }

    fun versionOf(productId: Long, index: String = "products"): Long {
        val response = openSearchClient
            .get({ request -> request.index(index).id(productId.toString()) }, JsonData::class.java)
        return if (response.found()) checkNotNull(response.version()) else 0
    }

    fun refreshProducts() {
        openSearchClient.indices().refresh { request -> request.index("products").ignoreUnavailable(true) }
    }

    fun indexerContainers(): List<MessageListenerContainer> {
        return kafkaListenerEndpointRegistry.listenerContainers.filter { container ->
            container.groupId == INDEXING_GROUP
        }
    }

    fun rankingContainers(): List<MessageListenerContainer> {
        return kafkaListenerEndpointRegistry.listenerContainers.filter { container ->
            container.groupId == RANKING_GROUP
        }
    }

    fun topicReader(topic: String): TopicReader {
        return TopicReader(Containers.kafka.bootstrapServers, topic)
    }

    fun clearLocalCache() {
        localCachedPopularSnapshotAdapter.clear()
    }

    fun <T : Any> bean(type: Class<T>): T {
        return applicationContext.getBean(type)
    }

    fun applyOrderEvent(
        eventId: String = UUID.randomUUID().toString(),
        direction: SaleDirection = SaleDirection.SOLD,
        paidAt: Instant? = TestClock.instant(),
        items: List<Pair<Long, Long>>,
    ): ApplyOutcome {
        return applyOrderEventService(
            ApplyOrderEventCommand(
                eventId = eventId,
                direction = direction,
                paidAt = paidAt,
                items = items.map { (productId, quantity) -> SoldItem(productId = productId, quantity = quantity) },
            ),
        )
    }

    fun markReady() {
        rebuildRankingService(RebuildRankingCommand()) shouldBe RebuildRankingResult.REBUILT
    }

    fun scores(): Map<Long, Long> {
        val totals = mutableMapOf<Long, Long>()
        rankingPolicy.window.bucketsAt(TestClock.instant()).forEach { bucket ->
            bucketScores(bucket).forEach { (productId, score) ->
                totals[productId] = (totals[productId] ?: 0L) + score
            }
        }
        return totals.filterValues { score -> score > 0 }
    }

    fun bucketScores(bucket: Long): Map<Long, Long> {
        val entries = stringRedisTemplate.opsForZSet().rangeWithScores(RankingKeys.bucket(bucket), 0, -1).orEmpty()
        return entries.associate { entry ->
            RankingKeys.productIdOf(checkNotNull(entry.value)) to checkNotNull(entry.score).toLong()
        }
    }

    fun currentBucket(): Long {
        return rankingPolicy.window.bucketOf(TestClock.instant())
    }

    fun redisCommandCalls(command: String): Long {
        val stats = rankingRedis.valkeyCli("INFO", "commandstats")
        val line = stats.lines().firstOrNull { text -> text.startsWith("cmdstat_$command:") } ?: return 0L
        return line.substringAfter("calls=").substringBefore(",").toLong()
    }

    fun <T> concurrently(threadCount: Int, task: (Int) -> T): List<T> {
        val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(threadCount)
        val futures = (0 until threadCount).map { index ->
            pool.submit<T> {
                start.await()
                task(index)
            }
        }
        start.countDown()
        val results = futures.map { future -> future.get(CONCURRENT_TIMEOUT_SECONDS, TimeUnit.SECONDS) }
        pool.shutdown()
        return results
    }

    companion object {
        val INDEXING_GROUP = "catalog-indexer-it-${UUID.randomUUID()}"
        val RANKING_GROUP = "catalog-ranking-it-${UUID.randomUUID()}"
        private const val PRODUCT_EVENT_PARTITIONS = 3
        private const val ORDER_EVENT_PARTITIONS = 3
        private const val ASSIGNED_PARTITIONS = PRODUCT_EVENT_PARTITIONS + ORDER_EVENT_PARTITIONS
        private const val RANKING_REDIS_MAX_MEMORY = "256mb"
        private const val CONCURRENT_TIMEOUT_SECONDS = 60L

        val orderStub = OrderStub()

        // 왜: 운영 랭킹 Redis처럼 메모리 상한과 noeviction을 걸어 쿠폰용 Containers.valkey와 따로 둠
        val rankingRedis: GenericContainer<*> by lazy {
            Containers
                .valkeyWithMemoryLimit(RANKING_REDIS_MAX_MEMORY, "noeviction")
                .also { container -> container.start() }
        }

        // 왜: 소비자를 띄우는 다른 시험이 먼저 돌면 브로커가 토픽을 파티션 1개로 자동 생성해 이 시험의 파티션 수 기대가 어긋남
        fun createTopics() {
            KafkaSupport.createTopic(ProductEventTopics.PRODUCT_EVENTS, PRODUCT_EVENT_PARTITIONS)
            KafkaSupport.createTopic(OrderEventListener.ORDER_EVENTS_TOPIC, ORDER_EVENT_PARTITIONS)
        }

        @JvmStatic
        @DynamicPropertySource
        fun registerProperties(registry: DynamicPropertyRegistry) {
            createTopics()
            registry.add("catalog.opensearch.uri") { Containers.openSearchUrl }
            registry.add("catalog.order.base-url") { orderStub.url }
            registry.add("catalog.ranking.order.base-url") { orderStub.url }
            registry.add("catalog.indexing.consumer-group") { INDEXING_GROUP }
            registry.add("catalog.ranking.consumer-group") { RANKING_GROUP }
            registry.add("spring.kafka.bootstrap-servers") { Containers.kafka.bootstrapServers }
            registry.add("spring.data.redis.host") { rankingRedis.host }
            registry.add("spring.data.redis.port") { rankingRedis.getMappedPort(Containers.VALKEY_PORT) }
            registry.add("commerce.internal-service-token") { InternalService.TOKEN }
        }
    }
}
