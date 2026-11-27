package com.daon.commerce.system.support

import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.wait.strategy.Wait
import org.testcontainers.images.builder.ImageFromDockerfile
import java.time.Duration

object CatalogContainers {
    const val OPENSEARCH_PORT = 9200
    const val RANKING_REDIS_PORT = 6379
    private const val OPENSEARCH_VERSION = "3.10.1"
    private const val OPENSEARCH_HEAP = "-Xms512m -Xmx512m"
    private const val RANKING_REDIS_MAX_MEMORY = "256mb"
    private val openSearchStartupTimeout = Duration.ofMinutes(5)

    fun openSearch(): GenericContainer<*> {
        val image = ImageFromDockerfile("commerce/opensearch-nori:$OPENSEARCH_VERSION", false)
            .withDockerfileFromBuilder { builder ->
                builder
                    .from("opensearchproject/opensearch:$OPENSEARCH_VERSION")
                    .run("/usr/share/opensearch/bin/opensearch-plugin install --batch analysis-nori")
                    .build()
            }
        return GenericContainer(image)
            .withEnv("discovery.type", "single-node")
            .withEnv("DISABLE_SECURITY_PLUGIN", "true")
            .withEnv("DISABLE_INSTALL_DEMO_CONFIG", "true")
            .withEnv("OPENSEARCH_JAVA_OPTS", OPENSEARCH_HEAP)
            .withEnv("cluster.routing.allocation.disk.threshold_enabled", "false")
            .withExposedPorts(OPENSEARCH_PORT)
            .waitingFor(
                Wait
                    .forHttp("/_cluster/health?wait_for_status=yellow&timeout=60s")
                    .forPort(OPENSEARCH_PORT)
                    .forStatusCode(200)
                    .withStartupTimeout(openSearchStartupTimeout),
            )
    }

    fun rankingRedis(): GenericContainer<*> {
        return GenericContainer("redis:7.4-alpine")
            .withExposedPorts(RANKING_REDIS_PORT)
            .withCommand(
                "redis-server",
                "--maxmemory",
                RANKING_REDIS_MAX_MEMORY,
                "--maxmemory-policy",
                "noeviction",
            )
    }

    fun urlOf(openSearch: GenericContainer<*>): String {
        return "http://${openSearch.host}:${openSearch.getMappedPort(OPENSEARCH_PORT)}"
    }
}
