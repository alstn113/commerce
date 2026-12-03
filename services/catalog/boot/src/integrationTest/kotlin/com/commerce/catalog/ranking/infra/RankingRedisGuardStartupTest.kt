package com.commerce.catalog.ranking.infra

import com.commerce.catalog.CatalogApplication
import com.commerce.catalog.CatalogIntegrationTest
import com.commerce.support.Containers
import com.commerce.support.Images
import com.commerce.support.causes
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.context.ConfigurableApplicationContext
import org.testcontainers.containers.GenericContainer
import java.util.UUID

class RankingRedisGuardStartupTest {
    @Test
    fun `퇴출 정책이 noeviction이 아닌 Redis에는 시작하지 않는다`() {
        GenericContainer(Images.valkey)
            .withExposedPorts(Containers.VALKEY_PORT)
            .withCommand("valkey-server", "--maxmemory-policy", "allkeys-lru")
            .use { evictingRedis ->
                evictingRedis.start()

                val failure = shouldThrow<Exception> {
                    startCatalog(
                        "--spring.data.redis.host=${evictingRedis.host}",
                        "--spring.data.redis.port=${evictingRedis.getMappedPort(Containers.VALKEY_PORT)}",
                    )
                }

                failure.causes().any { cause -> cause.message?.contains("noeviction") == true } shouldBe true
            }
    }

    @Test
    fun `퇴출 정책을 읽을 권한이 없어 확인하지 못하면 기동을 거절한다`() {
        infoDeniedRedis().use { restrictedRedis ->
            restrictedRedis.start()
            val port = restrictedRedis.getMappedPort(Containers.VALKEY_PORT)

            val failure = shouldThrow<Exception> {
                startCatalog(
                    "--spring.data.redis.host=${restrictedRedis.host}",
                    "--spring.data.redis.port=$port",
                )
            }

            failure.causes().any { cause -> cause.message?.contains("확인하지 못했습니다") == true } shouldBe true
        }
    }

    @Test
    fun `noeviction을 요구하지 않으면 퇴출 정책을 읽지 못해도 시작한다`() {
        infoDeniedRedis().use { restrictedRedis ->
            restrictedRedis.start()

            startCatalog(
                "--spring.data.redis.host=${restrictedRedis.host}",
                "--spring.data.redis.port=${restrictedRedis.getMappedPort(Containers.VALKEY_PORT)}",
                "--catalog.ranking.redis.require-noeviction=false",
            ).use { context -> context.isRunning shouldBe true }
        }
    }

    @Test
    fun `noeviction이면 정상으로 시작한다`() {
        startCatalog(
            "--spring.data.redis.host=${CatalogIntegrationTest.rankingRedis.host}",
            "--spring.data.redis.port=${CatalogIntegrationTest.rankingRedis.getMappedPort(Containers.VALKEY_PORT)}",
        ).use { context -> context.isRunning shouldBe true }
    }

    private fun infoDeniedRedis(): GenericContainer<*> {
        return GenericContainer(Images.valkey)
            .withExposedPorts(Containers.VALKEY_PORT)
            .withCommand("valkey-server", "--user", "default", "on", "nopass", "~*", "&*", "+@all", "-info")
    }

    private fun startCatalog(vararg arguments: String): ConfigurableApplicationContext {
        CatalogIntegrationTest.createTopics()
        return SpringApplicationBuilder(CatalogApplication::class.java)
            .profiles("test")
            .run(
                "--server.port=0",
                "--commerce.jobs-enabled=false",
                "--catalog.opensearch.uri=http://localhost:1",
                "--spring.kafka.bootstrap-servers=${Containers.kafka.bootstrapServers}",
                "--catalog.ranking.consumer-group=catalog-ranking-guard-${UUID.randomUUID()}",
                *arguments,
            )
    }
}
