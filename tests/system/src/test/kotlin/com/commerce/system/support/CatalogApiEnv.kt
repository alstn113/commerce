package com.commerce.system.support

import com.commerce.catalog.CatalogApplication
import com.commerce.support.Containers
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.boot.web.server.servlet.context.ServletWebServerApplicationContext
import java.util.UUID

object CatalogApiEnv {
    val app: ServletWebServerApplicationContext by lazy {
        SpringApplicationBuilder(CatalogApplication::class.java)
            .properties("spring.config.name=catalog")
            .profiles(Env.TEST_PROFILE)
            .run(
                "--server.port=0",
                "--commerce.jobs-enabled=false",
                "--catalog.opensearch.uri=http://localhost:1",
                "--catalog.indexing.auto-startup=false",
                "--catalog.indexing.bootstrap-reindex=false",
                "--catalog.ranking.consumer-group=catalog-ranking-api-${UUID.randomUUID()}",
                "--spring.kafka.bootstrap-servers=${Env.kafka.bootstrapServers}",
                "--spring.data.redis.host=${CatalogEnv.rankingRedis.host}",
                "--spring.data.redis.port=${redisPort()}",
            ) as ServletWebServerApplicationContext
    }

    val url: String by lazy { "http://localhost:${app.webServer!!.port}" }

    private fun redisPort(): Int {
        return CatalogEnv.rankingRedis.getMappedPort(Containers.VALKEY_PORT)
    }
}
