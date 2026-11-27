package com.daon.commerce.system.support

import org.opensearch.client.opensearch.OpenSearchClient
import org.testcontainers.containers.GenericContainer

object CatalogEnv {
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
