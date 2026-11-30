package com.commerce.catalog.ranking.infra

import com.commerce.catalog.CatalogApplication
import com.commerce.system.support.CatalogContainers
import com.commerce.system.support.CatalogEnv
import com.commerce.system.support.Env
import com.commerce.system.support.Images
import com.commerce.system.support.causes
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.context.ConfigurableApplicationContext
import org.testcontainers.containers.GenericContainer
import java.util.UUID

class RankingRedisGuardStartupTest {
    @Test
    fun `랭킹 Redis 설정이 쿠폰 Redis와 같은 인스턴스를 가리키면 기동을 거절한다`() {
        val failure = shouldThrow<Exception> {
            startCatalog(
                "--spring.data.redis.host=redis.internal",
                "--spring.data.redis.port=6390",
                "--catalog.ranking.redis.coupon-host=REDIS.internal",
                "--catalog.ranking.redis.coupon-port=6390",
            )
        }

        failure.causes().any { cause -> cause.message?.contains("같은 인스턴스") == true } shouldBe true
    }

    @Test
    fun `같은 주소를 localhost와 127_0_0_1로 다르게 써도 같은 인스턴스로 보고 거절한다`() {
        val failure = shouldThrow<Exception> {
            startCatalog(
                "--spring.data.redis.host=127.0.0.1",
                "--spring.data.redis.port=6390",
                "--catalog.ranking.redis.coupon-host=localhost",
                "--catalog.ranking.redis.coupon-port=6390",
            )
        }

        failure.causes().any { cause -> cause.message?.contains("같은 인스턴스") == true } shouldBe true
    }

    @Test
    fun `접속을 URL로 지정해도 실제 접속 대상이 쿠폰 Redis와 같으면 기동을 거절한다`() {
        val failure = shouldThrow<Exception> {
            startCatalog(
                "--spring.data.redis.url=redis://127.0.0.1:6390",
                "--catalog.ranking.redis.coupon-host=localhost",
                "--catalog.ranking.redis.coupon-port=6390",
            )
        }

        failure.causes().any { cause -> cause.message?.contains("같은 인스턴스") == true } shouldBe true
    }

    @Test
    fun `퇴출 정책이 noeviction이 아닌 Redis에는 시작하지 않는다`() {
        GenericContainer(Images.valkey)
            .withExposedPorts(CatalogContainers.RANKING_REDIS_PORT)
            .withCommand("valkey-server", "--maxmemory-policy", "allkeys-lru")
            .use { evictingRedis ->
                evictingRedis.start()

                val failure = shouldThrow<Exception> {
                    startCatalog(
                        "--spring.data.redis.host=${evictingRedis.host}",
                        "--spring.data.redis.port=${evictingRedis.getMappedPort(CatalogContainers.RANKING_REDIS_PORT)}",
                    )
                }

                failure.causes().any { cause -> cause.message?.contains("noeviction") == true } shouldBe true
            }
    }

    @Test
    fun `퇴출 정책을 읽을 권한이 없어 확인하지 못하면 기동을 거절한다`() {
        infoDeniedRedis().use { restrictedRedis ->
            restrictedRedis.start()
            val port = restrictedRedis.getMappedPort(CatalogContainers.RANKING_REDIS_PORT)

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
                "--spring.data.redis.port=${restrictedRedis.getMappedPort(CatalogContainers.RANKING_REDIS_PORT)}",
                "--catalog.ranking.redis.require-noeviction=false",
            ).use { context -> context.isRunning shouldBe true }
        }
    }

    @Test
    fun `다른 인스턴스이고 noeviction이면 정상으로 시작한다`() {
        startCatalog(
            "--spring.data.redis.host=${CatalogEnv.rankingRedis.host}",
            "--spring.data.redis.port=${CatalogEnv.rankingRedis.getMappedPort(CatalogContainers.RANKING_REDIS_PORT)}",
            "--catalog.ranking.redis.coupon-host=${Env.redis.host}",
            "--catalog.ranking.redis.coupon-port=${Env.redis.getMappedPort(CatalogContainers.RANKING_REDIS_PORT)}",
        ).use { context -> context.isRunning shouldBe true }
    }

    private fun infoDeniedRedis(): GenericContainer<*> {
        return GenericContainer(Images.valkey)
            .withExposedPorts(CatalogContainers.RANKING_REDIS_PORT)
            .withCommand("valkey-server", "--user", "default", "on", "nopass", "~*", "&*", "+@all", "-info")
    }

    private fun startCatalog(vararg arguments: String): ConfigurableApplicationContext {
        return SpringApplicationBuilder(CatalogApplication::class.java)
            .properties("spring.config.name=catalog")
            .profiles(Env.TEST_PROFILE)
            .run(
                "--server.port=0",
                "--commerce.jobs-enabled=false",
                "--catalog.opensearch.uri=http://localhost:1",
                "--spring.kafka.bootstrap-servers=${Env.kafka.bootstrapServers}",
                "--catalog.ranking.consumer-group=catalog-ranking-guard-${UUID.randomUUID()}",
                *arguments,
            )
    }
}
