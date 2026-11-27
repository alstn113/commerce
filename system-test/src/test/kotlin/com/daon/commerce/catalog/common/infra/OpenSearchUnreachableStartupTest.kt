package com.daon.commerce.catalog.common.infra

import com.daon.commerce.catalog.CatalogApplication
import com.daon.commerce.system.support.CatalogContainers
import com.daon.commerce.system.support.CatalogEnv
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.boot.builder.SpringApplicationBuilder

class OpenSearchUnreachableStartupTest {
    @Test
    fun `OpenSearch에 닿지 않아도 서비스가 뜬다`() {
        val redisPort = CatalogEnv.rankingRedis.getMappedPort(CatalogContainers.RANKING_REDIS_PORT)

        SpringApplicationBuilder(CatalogApplication::class.java)
            .properties("spring.config.name=catalog")
            .profiles("test")
            .run(
                "--server.port=0",
                "--catalog.opensearch.uri=http://localhost:1",
                "--commerce.jobs-enabled=false",
                "--spring.data.redis.host=${CatalogEnv.rankingRedis.host}",
                "--spring.data.redis.port=$redisPort",
            ).use { context -> context.isRunning shouldBe true }
    }
}
