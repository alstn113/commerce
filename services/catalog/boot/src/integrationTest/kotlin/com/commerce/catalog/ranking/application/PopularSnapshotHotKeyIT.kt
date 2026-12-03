package com.commerce.catalog.ranking.application

import com.commerce.catalog.CatalogIntegrationTest
import com.commerce.catalog.ranking.application.dto.PopularProductsQuery
import com.commerce.catalog.ranking.application.dto.RefreshPopularSnapshotResult
import com.commerce.catalog.ranking.application.exception.PopularUnavailableException
import com.commerce.catalog.ranking.infra.redis.RankingKeys
import com.commerce.support.TestClock
import com.commerce.support.valkeyCli
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.ints.shouldBeLessThanOrEqual
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.concurrent.TimeUnit

class PopularSnapshotHotKeyIT : CatalogIntegrationTest() {
    private val query = PopularProductsQuery(limit = 20)

    @Test
    fun `스냅샷이 논리 만료된 뒤 동시 요청 200개가 몰려도 요청은 order를 부르지 않고 낡은 값을 받는다`() {
        publishSnapshot()
        TestClock.advance(SOFT_EXPIRED)

        val results = concurrently(REQUESTS) { getPopularProductsService(query) }

        results.all { result -> result.stale } shouldBe true
        results.all { result -> result.items.map { item -> item.productId } == listOf(101L, 102L) } shouldBe true
        orderStub.lookupRequests.size shouldBe 0
    }

    @Test
    fun `서빙 상한을 넘으면 요청이 몰려도 낡은 값을 주지 않고 order도 부르지 않으며 정기 갱신이 되살린다`() {
        publishSnapshot()
        TestClock.advance(HARD_EXPIRED)

        concurrently(REQUESTS) { shouldThrow<PopularUnavailableException> { getPopularProductsService(query) } }
        orderStub.lookupRequests.size shouldBe 0

        refreshPopularSnapshotService() shouldBe RefreshPopularSnapshotResult.REFRESHED
        clearLocalCache()
        getPopularProductsService(query).stale shouldBe false
        orderStub.lookupRequests.size shouldBe 1
    }

    @Test
    fun `worker가 겹쳐 갱신해도 스냅샷은 온전하고 더 새로운 스냅샷을 옛 갱신이 덮지 않는다`() {
        publishSnapshot()

        val overlapped = concurrently(2) { refreshPopularSnapshotService() }

        overlapped shouldBe listOf(RefreshPopularSnapshotResult.REFRESHED, RefreshPopularSnapshotResult.REFRESHED)
        clearLocalCache()
        getPopularProductsService(query).items.map { item -> item.productId } shouldBe listOf(101L, 102L)

        TestClock.advance(Duration.ofSeconds(5))
        refreshPopularSnapshotService() shouldBe RefreshPopularSnapshotResult.REFRESHED
        val newerBuiltAt = builtAtMillis()
        TestClock.reset()
        refreshPopularSnapshotService() shouldBe RefreshPopularSnapshotResult.NEWER_EXISTS
        builtAtMillis() shouldBe newerBuiltAt
    }

    @Test
    fun `로컬 캐시는 요청이 몰려도 Redis 스냅샷 읽기를 로컬 TTL당 한 번 안팎으로 줄인다`() {
        publishSnapshot()
        clearLocalCache()
        rankingRedis.valkeyCli("CONFIG", "RESETSTAT")
        val startedAt = System.nanoTime()

        repeat(REQUESTS * 5) { getPopularProductsService(query) }

        val elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt)
        val snapshotReads = redisCommandCalls("hgetall")
        println("스냅샷 읽기 요청 ${REQUESTS * 5}회, 경과 ${elapsedMillis}ms, Redis HGETALL $snapshotReads 회")
        snapshotReads.toInt() shouldBeLessThanOrEqual (elapsedMillis / LOCAL_TTL_MILLIS + 2).toInt()
    }

    private fun builtAtMillis(): Long {
        val builtAt = stringRedisTemplate.opsForHash<String, String>().get(RankingKeys.SNAPSHOT, "builtAt")
        return checkNotNull(builtAt).toLong()
    }

    private fun publishSnapshot() {
        orderStub.product(101)
        orderStub.product(102)
        markReady()
        applyOrderEvent(items = listOf(101L to 5L, 102L to 3L))
        refreshPopularSnapshotService() shouldBe RefreshPopularSnapshotResult.REFRESHED
        orderStub.lookupRequests.clear()
        clearLocalCache()
    }

    companion object {
        private const val REQUESTS = 200
        private const val LOCAL_TTL_MILLIS = 100L
        private val SOFT_EXPIRED = Duration.ofSeconds(11)
        private val HARD_EXPIRED = Duration.ofSeconds(60)
    }
}
