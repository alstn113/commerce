package com.daon.commerce.system.support

import com.daon.commerce.catalog.indexing.domain.ProductEventTopics
import org.apache.kafka.clients.admin.AdminClient
import org.apache.kafka.clients.admin.NewTopic
import org.apache.kafka.common.errors.TopicExistsException
import org.opensearch.client.opensearch.OpenSearchClient
import org.testcontainers.containers.GenericContainer
import java.util.UUID
import java.util.concurrent.ExecutionException

object CatalogEnv {
    private const val PRODUCT_EVENT_PARTITIONS = 3

    val orderProducts = OrderProductStub()

    val indexingGroup = "catalog-indexer-it-${UUID.randomUUID()}"

    val productEventsTopic: String by lazy {
        AdminClient.create(mapOf<String, Any>("bootstrap.servers" to Env.kafka.bootstrapServers)).use { admin ->
            try {
                admin
                    .createTopics(listOf(NewTopic(ProductEventTopics.PRODUCT_EVENTS, PRODUCT_EVENT_PARTITIONS, 1)))
                    .all()
                    .get()
            } catch (exception: ExecutionException) {
                if (exception.cause !is TopicExistsException) {
                    throw exception
                }
            }
        }
        ProductEventTopics.PRODUCT_EVENTS
    }

    val opensearch: GenericContainer<*> by lazy {
        CatalogContainers.openSearch().also { container -> container.start() }
    }

    val rankingRedis: GenericContainer<*> by lazy {
        CatalogContainers.rankingRedis().also { container -> container.start() }
    }

    val opensearchUrl: String by lazy { CatalogContainers.urlOf(opensearch) }

    fun deleteAllIndices(openSearchClient: OpenSearchClient) {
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

    fun flushRankingRedis() {
        rankingRedis.execInContainer("redis-cli", "FLUSHALL")
    }
}
