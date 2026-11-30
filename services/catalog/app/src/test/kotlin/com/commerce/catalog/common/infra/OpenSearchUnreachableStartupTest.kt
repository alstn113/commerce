package com.commerce.catalog.common.infra

import com.commerce.catalog.CatalogApplication
import com.commerce.catalog.CatalogIntegrationTest
import com.commerce.support.Containers
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.boot.builder.SpringApplicationBuilder

class OpenSearchUnreachableStartupTest {
    @Test
    fun `OpenSearch에 닿지 않아도 서비스가 뜬다`() {
        val redisPort = CatalogIntegrationTest.rankingRedis.getMappedPort(Containers.VALKEY_PORT)

        SpringApplicationBuilder(CatalogApplication::class.java)
            .properties("spring.config.name=catalog")
            .profiles("test")
            .run(
                "--server.port=0",
                "--catalog.opensearch.uri=http://localhost:1",
                "--commerce.jobs-enabled=false",
                "--spring.data.redis.host=${CatalogIntegrationTest.rankingRedis.host}",
                "--spring.data.redis.port=$redisPort",
            ).use { context -> context.isRunning shouldBe true }
    }
}
