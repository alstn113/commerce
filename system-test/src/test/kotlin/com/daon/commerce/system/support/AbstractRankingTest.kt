package com.daon.commerce.system.support

import com.daon.commerce.catalog.ranking.application.ApplyOrderEventService
import com.daon.commerce.catalog.ranking.application.GetPopularProductsService
import com.daon.commerce.catalog.ranking.application.PopularSnapshotRefreshHandler
import com.daon.commerce.catalog.ranking.application.RankingPolicy
import com.daon.commerce.catalog.ranking.application.RebuildRankingService
import com.daon.commerce.catalog.ranking.application.RefreshPopularSnapshotService
import com.daon.commerce.catalog.ranking.application.dto.ApplyOrderEventCommand
import com.daon.commerce.catalog.ranking.application.dto.RebuildRankingCommand
import com.daon.commerce.catalog.ranking.application.dto.RebuildRankingResult
import com.daon.commerce.catalog.ranking.domain.ApplyOutcome
import com.daon.commerce.catalog.ranking.domain.SaleDirection
import com.daon.commerce.catalog.ranking.domain.SoldItem
import com.daon.commerce.catalog.ranking.infra.cache.LocalCachedPopularSnapshotAdapter
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.BeforeEach
import org.springframework.data.redis.core.StringRedisTemplate
import java.time.Duration
import java.time.Instant
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

abstract class AbstractRankingTest {
    val applyOrderEventService: ApplyOrderEventService by lazy { bean(ApplyOrderEventService::class.java) }

    val getPopularProductsService: GetPopularProductsService by lazy { bean(GetPopularProductsService::class.java) }

    val refreshPopularSnapshotService: RefreshPopularSnapshotService by lazy {
        bean(RefreshPopularSnapshotService::class.java)
    }

    val rebuildRankingService: RebuildRankingService by lazy { bean(RebuildRankingService::class.java) }

    val popularSnapshotRefreshHandler: PopularSnapshotRefreshHandler by lazy {
        bean(PopularSnapshotRefreshHandler::class.java)
    }

    val rankingPolicy: RankingPolicy by lazy { bean(RankingPolicy::class.java) }

    val stringRedisTemplate: StringRedisTemplate by lazy { bean(StringRedisTemplate::class.java) }

    val orderStub: OrderRankingStub
        get() {
            return RankingEnv.orderStub
        }

    val catalogApi by lazy { Http { RankingEnv.url } }

    @BeforeEach
    fun clean() {
        RankingEnv.app
        RankingEnv.orderStub.reset()
        RankingEnv.flushRedis()
        TestClock.reset()
        clearLocalCache()
        bean(CircuitBreakerRegistry::class.java).allCircuitBreakers.forEach { circuitBreaker -> circuitBreaker.reset() }
    }

    fun clearLocalCache() {
        bean(LocalCachedPopularSnapshotAdapter::class.java).clear()
    }

    fun <T : Any> bean(type: Class<T>): T {
        return RankingEnv.app.getBean(type)
    }

    fun apply(
        eventId: String = UUID.randomUUID().toString(),
        direction: SaleDirection = SaleDirection.SOLD,
        paidAt: Instant? = TestClock.instant(),
        items: List<Pair<Long, Long>>,
    ): ApplyOutcome {
        return applyOrderEventService(
            ApplyOrderEventCommand(
                eventId = eventId,
                direction = direction,
                paidAt = paidAt,
                items = items.map { (productId, quantity) -> SoldItem(productId = productId, quantity = quantity) },
            ),
        )
    }

    fun markReady() {
        rebuildRankingService(RebuildRankingCommand()) shouldBe RebuildRankingResult.REBUILT
    }

    fun scores(): Map<Long, Long> {
        return RankingScores.inWindow()
    }

    fun bucketScores(bucket: Long): Map<Long, Long> {
        return RankingScores.inBucket(bucket)
    }

    fun currentBucket(): Long {
        return rankingPolicy.window.bucketOf(TestClock.instant())
    }

    fun redisCommandCalls(command: String): Long {
        val stats = CatalogEnv.rankingRedis.execInContainer("redis-cli", "INFO", "commandstats").stdout
        val line = stats.lines().firstOrNull { text -> text.startsWith("cmdstat_$command:") } ?: return 0L
        return line.substringAfter("calls=").substringBefore(",").toLong()
    }

    fun <T> concurrently(
        threadCount: Int,
        task: (Int) -> T,
    ): List<T> {
        val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(threadCount)
        val futures = (0 until threadCount).map { index ->
            pool.submit<T> {
                start.await()
                task(index)
            }
        }
        start.countDown()
        val results = futures.map { future -> future.get(CONCURRENT_TIMEOUT_SECONDS, TimeUnit.SECONDS) }
        pool.shutdown()
        return results
    }

    fun eventually(
        timeout: Duration = Duration.ofSeconds(EVENTUAL_TIMEOUT_SECONDS),
        block: () -> Unit,
    ) {
        val deadline = System.nanoTime() + timeout.toNanos()
        while (true) {
            try {
                return block()
            } catch (error: AssertionError) {
                if (System.nanoTime() > deadline) {
                    throw error
                }
            }
            Thread.sleep(POLL_INTERVAL_MILLIS)
        }
    }

    companion object {
        private const val CONCURRENT_TIMEOUT_SECONDS = 60L
        private const val EVENTUAL_TIMEOUT_SECONDS = 20L
        private const val POLL_INTERVAL_MILLIS = 50L
    }
}
