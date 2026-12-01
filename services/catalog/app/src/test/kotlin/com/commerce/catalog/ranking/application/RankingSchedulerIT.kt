package com.commerce.catalog.ranking.application

import com.commerce.catalog.CatalogApplication
import com.commerce.catalog.CatalogIntegrationTest
import com.commerce.catalog.ranking.infra.redis.RankingKeys
import com.commerce.support.Containers
import com.commerce.support.consistently
import com.commerce.support.eventually
import com.commerce.support.valkeyCli
import io.kotest.matchers.ints.shouldBeGreaterThan
import io.kotest.matchers.longs.shouldBeGreaterThan
import io.kotest.matchers.longs.shouldBeLessThanOrEqual
import org.junit.jupiter.api.Test
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.context.ConfigurableApplicationContext
import java.time.Instant
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class RankingSchedulerIT : CatalogIntegrationTest() {
    @Test
    fun `재구축이 오래 걸리는 동안에도 스냅샷 정기 갱신은 계속 진행된다`() {
        orderStub.product(101)
        markReady()
        orderStub.salesRequests.clear()
        val currentBucket = rankingPolicy.window.bucketOf(Instant.now())
        stringRedisTemplate.opsForZSet().add(RankingKeys.bucket(currentBucket), RankingKeys.member(101), 5.0)
        val rebuildGate = CountDownLatch(1)
        orderStub.onSalesRequest = { rebuildGate.await(GATE_TIMEOUT_SECONDS, TimeUnit.SECONDS) }
        startScheduledCatalog().use {
            // 왜: 재구축이 멈춘 채 컨텍스트를 닫으면 스케줄러 종료가 진행 중인 작업을 기다려 30초가 걸리므로 닫기 전에 푼다
            try {
                eventually { orderStub.salesRequests.size shouldBeGreaterThan 0 }
                var firstBuiltAt = 0L
                eventually {
                    firstBuiltAt = builtAtMillis()
                    firstBuiltAt shouldBeGreaterThan 0L
                }

                eventually { builtAtMillis() shouldBeGreaterThan firstBuiltAt }
            } finally {
                rebuildGate.countDown()
            }
        }
    }

    @Test
    fun `worker 둘이 정기 갱신을 동시에 돌려도 임대 시간 안에는 한 worker만 집계한다`() {
        orderStub.product(101)
        markReady()
        val currentBucket = rankingPolicy.window.bucketOf(Instant.now())
        stringRedisTemplate.opsForZSet().add(RankingKeys.bucket(currentBucket), RankingKeys.member(101), 5.0)

        startScheduledCatalog(snapshotLockMin = LEASE).use {
            startScheduledCatalog(snapshotLockMin = LEASE).use {
                eventually { redisCommandCalls("zunionstore") shouldBeGreaterThan 0L }
                rankingRedis.valkeyCli("CONFIG", "RESETSTAT")

                consistently(durationMillis = OBSERVATION_MILLIS) {
                    redisCommandCalls("zunionstore") shouldBeLessThanOrEqual 1L
                }
            }
        }
    }

    private fun builtAtMillis(): Long {
        val builtAt = stringRedisTemplate.opsForHash<String, String>().get(RankingKeys.SNAPSHOT, "builtAt")
        return builtAt?.toLong() ?: 0L
    }

    private fun startScheduledCatalog(snapshotLockMin: String = "0s"): ConfigurableApplicationContext {
        val redisPort = rankingRedis.getMappedPort(Containers.VALKEY_PORT)
        return SpringApplicationBuilder(CatalogApplication::class.java)
            .profiles("test")
            .run(
                "--server.port=0",
                "--commerce.jobs-enabled=true",
                "--catalog.opensearch.uri=http://localhost:1",
                "--catalog.indexing.auto-startup=false",
                "--catalog.indexing.bootstrap-reindex=false",
                "--spring.kafka.bootstrap-servers=${Containers.kafka.bootstrapServers}",
                "--spring.data.redis.host=${rankingRedis.host}",
                "--spring.data.redis.port=$redisPort",
                "--catalog.ranking.consumer-group=catalog-ranking-scheduler-${UUID.randomUUID()}",
                "--catalog.ranking.order.base-url=${orderStub.url}",
                "--catalog.ranking.order.read-timeout=${GATE_TIMEOUT_SECONDS}s",
                "--catalog.ranking.snapshot-interval=100ms",
                "--catalog.ranking.snapshot-lock-min=$snapshotLockMin",
                "--catalog.ranking.rebuild-check-interval=100ms",
                "--catalog.ranking.rebuild-interval=1s",
            )
    }

    companion object {
        private const val GATE_TIMEOUT_SECONDS = 30L
        private const val LEASE = "4s"
        private const val OBSERVATION_MILLIS = 1_500L
    }
}
