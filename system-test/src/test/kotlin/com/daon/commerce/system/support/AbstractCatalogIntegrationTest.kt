package com.daon.commerce.system.support

import com.daon.commerce.catalog.CatalogApplication
import com.daon.commerce.catalog.config.InternalServiceAuthorizationManager.Companion.INTERNAL_SERVICE_TOKEN_HEADER
import org.junit.jupiter.api.BeforeEach
import org.opensearch.client.opensearch.OpenSearchClient
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.core.env.Environment
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource

@SpringBootTest(
    classes = [CatalogApplication::class],
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = ["spring.config.name=catalog", "commerce.jobs-enabled=false"],
)
@ActiveProfiles(Env.TEST_PROFILE)
abstract class AbstractCatalogIntegrationTest {
    @Autowired lateinit var environment: Environment

    @Autowired lateinit var openSearchClient: OpenSearchClient

    val catalogApi by lazy { Http { "http://localhost:${environment.getProperty("local.server.port")}" } }

    val catalogInternalApi by lazy {
        catalogApi.withHeader(INTERNAL_SERVICE_TOKEN_HEADER, Env.internalServiceToken)
    }

    companion object {
        @JvmStatic
        @DynamicPropertySource
        fun registerProperties(registry: DynamicPropertyRegistry) {
            registry.add("catalog.opensearch.uri") { CatalogEnv.opensearchUrl }
            registry.add("spring.kafka.bootstrap-servers") { Env.kafka.bootstrapServers }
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
    }
}
