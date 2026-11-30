package com.daon.commerce.catalog.ranking.application

import com.daon.commerce.catalog.CatalogApplication
import com.daon.commerce.catalog.ranking.infra.redis.RankingKeys
import com.daon.commerce.system.support.AbstractRankingTest
import com.daon.commerce.system.support.CatalogContainers
import com.daon.commerce.system.support.CatalogEnv
import com.daon.commerce.system.support.Env
import io.kotest.matchers.ints.shouldBeGreaterThan
import io.kotest.matchers.longs.shouldBeGreaterThan
import org.junit.jupiter.api.Test
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.context.ConfigurableApplicationContext
import java.time.Instant
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class RankingSchedulerIT : AbstractRankingTest() {
    @Test
    fun `재구축이 오래 걸리는 동안에도 스냅샷 정기 갱신은 계속 진행된다`() {
        orderStub.product(101)
        markReady()
        orderStub.salesRequests.clear()
        val currentBucket = rankingPolicy.window.bucketOf(Instant.now())
        stringRedisTemplate.opsForZSet().add(RankingKeys.bucket(currentBucket), RankingKeys.member(101), 5.0)
        val rebuildGate = CountDownLatch(1)
        orderStub.onSalesRequest = { rebuildGate.await(GATE_TIMEOUT_SECONDS, TimeUnit.SECONDS) }
        try {
            startScheduledCatalog().use {
                eventually { orderStub.salesRequests.size shouldBeGreaterThan 0 }
                var firstBuiltAt = 0L
                eventually {
                    firstBuiltAt = builtAtMillis()
                    firstBuiltAt shouldBeGreaterThan 0L
                }

                eventually { builtAtMillis() shouldBeGreaterThan firstBuiltAt }
            }
        } finally {
            rebuildGate.countDown()
        }
    }

    private fun builtAtMillis(): Long {
        val builtAt = stringRedisTemplate.opsForHash<String, String>().get(RankingKeys.SNAPSHOT, "builtAt")
        return builtAt?.toLong() ?: 0L
    }

    private fun startScheduledCatalog(): ConfigurableApplicationContext {
        val redisPort = CatalogEnv.rankingRedis.getMappedPort(CatalogContainers.RANKING_REDIS_PORT)
        return SpringApplicationBuilder(CatalogApplication::class.java)
            .properties("spring.config.name=catalog")
            .profiles(Env.TEST_PROFILE)
            .run(
                "--server.port=0",
                "--commerce.jobs-enabled=true",
                "--catalog.opensearch.uri=http://localhost:1",
                "--catalog.indexing.auto-startup=false",
                "--catalog.indexing.bootstrap-reindex=false",
                "--spring.kafka.bootstrap-servers=${Env.kafka.bootstrapServers}",
                "--spring.data.redis.host=${CatalogEnv.rankingRedis.host}",
                "--spring.data.redis.port=$redisPort",
                "--catalog.ranking.consumer-group=catalog-ranking-scheduler-${UUID.randomUUID()}",
                "--catalog.ranking.order.base-url=${orderStub.url}",
                "--catalog.ranking.order.read-timeout=${GATE_TIMEOUT_SECONDS}s",
                "--catalog.ranking.snapshot-interval=100ms",
                "--catalog.ranking.rebuild-check-interval=100ms",
                "--catalog.ranking.rebuild-interval=1s",
            )
    }

    companion object {
        private const val GATE_TIMEOUT_SECONDS = 30L
    }
}
