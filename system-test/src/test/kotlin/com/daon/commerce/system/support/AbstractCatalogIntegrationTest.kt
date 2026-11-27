package com.daon.commerce.system.support

import com.daon.commerce.catalog.CatalogApplication
import com.daon.commerce.catalog.config.InternalServiceAuthorizationManager.Companion.INTERNAL_SERVICE_TOKEN_HEADER
import com.daon.commerce.catalog.indexing.application.IndexProductEventsService
import com.daon.commerce.catalog.indexing.application.dto.IndexProductEventsCommand
import com.daon.commerce.catalog.indexing.application.dto.IndexProductEventsResult
import com.daon.commerce.catalog.indexing.application.port.ProductIndexPort
import com.daon.commerce.catalog.indexing.domain.ProductEventRecord
import org.junit.jupiter.api.BeforeEach
import org.opensearch.client.opensearch.OpenSearchClient
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.core.env.Environment
import org.springframework.kafka.config.KafkaListenerEndpointRegistry
import org.springframework.kafka.listener.MessageListenerContainer
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import java.time.Duration

@SpringBootTest(
    classes = [CatalogApplication::class],
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = ["spring.config.name=catalog", "commerce.jobs-enabled=false"],
)
@ActiveProfiles(Env.TEST_PROFILE)
abstract class AbstractCatalogIntegrationTest {
    @Autowired lateinit var environment: Environment

    @Autowired lateinit var openSearchClient: OpenSearchClient

    @Autowired lateinit var kafkaListenerEndpointRegistry: KafkaListenerEndpointRegistry

    @Autowired lateinit var indexProductEventsService: IndexProductEventsService

    @Autowired lateinit var productIndexPort: ProductIndexPort

    val catalogApi by lazy { Http { "http://localhost:${environment.getProperty("local.server.port")}" } }

    val catalogInternalApi by lazy {
        catalogApi.withHeader(INTERNAL_SERVICE_TOKEN_HEADER, Env.internalServiceToken)
    }

    companion object {
        private const val EVENTUAL_TIMEOUT_SECONDS = 30L
        private const val POLL_INTERVAL_MILLIS = 100L

        @JvmStatic
        @DynamicPropertySource
        fun registerProperties(registry: DynamicPropertyRegistry) {
            registry.add("catalog.opensearch.uri") { CatalogEnv.opensearchUrl }
            registry.add("catalog.order.base-url") { CatalogEnv.orderProducts.url }
            registry.add("catalog.indexing.consumer-group") { CatalogEnv.indexingGroup }
            registry.add("spring.kafka.bootstrap-servers") {
                CatalogEnv.productEventsTopic
                Env.kafka.bootstrapServers
            }
            registry.add("spring.data.redis.host") { CatalogEnv.rankingRedis.host }
            registry.add("spring.data.redis.port") {
                CatalogEnv.rankingRedis.getMappedPort(CatalogContainers.RANKING_REDIS_PORT)
            }
        }
    }

    @BeforeEach
    fun clean() {
        CatalogEnv.deleteAllIndices(openSearchClient)
        CatalogEnv.flushRankingRedis()
        CatalogEnv.orderProducts.reset()
        createLiveIndex()
    }

    fun createLiveIndex() {
        productIndexPort.swapLiveIndex(productIndexPort.createBuildingIndex())
    }

    fun indexProducts(vararg events: ProductEventRecord): IndexProductEventsResult {
        val result =
            indexProductEventsService(IndexProductEventsCommand(events = events.toList(), rejected = emptyList()))
        refreshProducts()
        return result
    }

    fun refreshProducts() {
        openSearchClient.indices().refresh { request -> request.index("products").ignoreUnavailable(true) }
    }

    fun eventually(
        timeout: Duration = Duration.ofSeconds(EVENTUAL_TIMEOUT_SECONDS),
        block: () -> Unit,
    ) {
        val deadline = System.nanoTime() + timeout.toNanos()
        while (true) {
            try {
                return block()
            } catch (error: AssertionError) {
                if (System.nanoTime() > deadline) {
                    throw error
                }
            }
            Thread.sleep(POLL_INTERVAL_MILLIS)
        }
    }

    fun indexerContainers(): List<MessageListenerContainer> {
        return kafkaListenerEndpointRegistry.listenerContainers.filter { container ->
            container.groupId == CatalogEnv.indexingGroup
        }
    }
}
