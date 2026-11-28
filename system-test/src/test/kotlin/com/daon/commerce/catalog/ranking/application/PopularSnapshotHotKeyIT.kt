package com.daon.commerce.catalog.ranking.application

import com.daon.commerce.catalog.ranking.application.dto.PopularProductsQuery
import com.daon.commerce.catalog.ranking.application.dto.RefreshPopularSnapshotResult
import com.daon.commerce.catalog.ranking.application.exception.PopularUnavailableException
import com.daon.commerce.catalog.ranking.application.port.PopularSnapshotRepository
import com.daon.commerce.catalog.ranking.application.port.ProductStatusPort
import com.daon.commerce.catalog.ranking.application.port.RankingBucketRepository
import com.daon.commerce.catalog.ranking.application.port.RankingLockPort
import com.daon.commerce.catalog.ranking.application.port.RankingRebuildRepository
import com.daon.commerce.catalog.ranking.domain.RankingLockName
import com.daon.commerce.catalog.ranking.infra.redis.RankingKeys
import com.daon.commerce.system.support.AbstractRankingTest
import com.daon.commerce.system.support.CatalogEnv
import com.daon.commerce.system.support.JitterOnlyCache
import com.daon.commerce.system.support.TestClock
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.ints.shouldBeLessThanOrEqual
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class PopularSnapshotHotKeyIT : AbstractRankingTest() {
    private val query = PopularProductsQuery(limit = 20)

    @Test
    fun `스냅샷이 논리 만료된 순간 동시 요청 200개가 몰려도 갱신은 한 번만 일어난다`() {
        publishSnapshot()
        TestClock.advance(SOFT_EXPIRED)
        val gate = CountDownLatch(1)
        orderStub.lookupGate = gate

        val results = concurrently(REQUESTS) { getPopularProductsService(query) }

        results.all { result -> result.stale } shouldBe true
        results.all { result -> result.items.map { item -> item.productId } == listOf(101L, 102L) } shouldBe true
        eventually {
            getPopularProductsService(query)
            orderStub.lookupRequests.size shouldBe 1
        }
        gate.countDown()
        eventually { getPopularProductsService(query).stale shouldBe false }
        orderStub.lookupRequests.size shouldBe 1
    }

    @Test
    fun `서버가 둘이어도 분산 락 덕에 갱신은 한 번만 일어나고 락을 얻은 쪽이 신선도를 다시 확인한다`() {
        publishSnapshot()
        TestClock.advance(SOFT_EXPIRED)
        val gate = CountDownLatch(1)
        orderStub.lookupGate = gate
        val otherServer = otherServerHandler()
        val firstRefresh = CompletableFuture.supplyAsync { popularSnapshotRefreshHandler.refresh(requireStale = true) }

        eventually { orderStub.lookupRequests.size shouldBe 1 }
        otherServer.refresh(requireStale = true) shouldBe RefreshPopularSnapshotResult.LOCK_NOT_ACQUIRED
        gate.countDown()

        firstRefresh.get(FUTURE_TIMEOUT_SECONDS, TimeUnit.SECONDS) shouldBe RefreshPopularSnapshotResult.REFRESHED
        otherServer.refresh(requireStale = true) shouldBe RefreshPopularSnapshotResult.STILL_FRESH
        orderStub.lookupRequests.size shouldBe 1
    }

    @Test
    fun `갱신이 느리면 요청은 기다리지 않고 낡은 값을 받고 서빙 상한을 넘으면 낡은 값을 주지 않는다`() {
        publishSnapshot()
        TestClock.advance(SOFT_EXPIRED)
        val gate = CountDownLatch(1)
        orderStub.lookupGate = gate

        val stale = getPopularProductsService(query)
        stale.stale shouldBe true
        stale.items.size shouldBe 2
        gate.count shouldBe 1L

        TestClock.advance(HARD_EXPIRED)
        shouldThrow<PopularUnavailableException> { getPopularProductsService(query) }
        eventually { orderStub.lookupRequests.size shouldBe 1 }
        gate.countDown()
        eventually { servedStaleness() shouldBe false }
    }

    @Test
    fun `락을 쥔 프로세스가 죽으면 락이 TTL로 풀려 다른 요청이 한 번 갱신한다`() {
        publishSnapshot()
        TestClock.advance(SOFT_EXPIRED)
        val deadHolder = bean(RankingLockPort::class.java).acquire(RankingLockName.REFRESH, Duration.ofMillis(800))
        checkNotNull(deadHolder)

        popularSnapshotRefreshHandler.refresh(requireStale = true) shouldBe
            RefreshPopularSnapshotResult.LOCK_NOT_ACQUIRED
        getPopularProductsService(query).stale shouldBe true
        orderStub.lookupRequests.size shouldBe 0

        eventually {
            clearLocalCache()
            getPopularProductsService(query).stale shouldBe false
        }
        orderStub.lookupRequests.size shouldBe 1
    }

    @Test
    fun `락이 만료될 만큼 느린 갱신은 늦게 끝나도 새 소유자의 락과 스냅샷을 건드리지 못한다`() {
        publishSnapshot()
        TestClock.advance(SOFT_EXPIRED)
        orderStub.product(103)
        val slowGate = CountDownLatch(1)
        orderStub.lookupGate = slowGate
        val slowRefresh = CompletableFuture.supplyAsync { popularSnapshotRefreshHandler.refresh(requireStale = true) }
        eventually { orderStub.lookupRequests.size shouldBe 1 }
        val lockKey = RankingKeys.lock(RankingLockName.REFRESH)
        stringRedisTemplate.expire(lockKey, Duration.ofMillis(1))
        eventually { stringRedisTemplate.hasKey(lockKey) shouldBe false }
        orderStub.lookupGate = null
        apply(items = listOf(103L to 9L))
        otherServerHandler().refresh(requireStale = true) shouldBe RefreshPopularSnapshotResult.REFRESHED
        val nextOwner = checkNotNull(
            bean(RankingLockPort::class.java).acquire(RankingLockName.REFRESH, Duration.ofSeconds(15)),
        )

        slowGate.countDown()

        slowRefresh.get(FUTURE_TIMEOUT_SECONDS, TimeUnit.SECONDS) shouldBe RefreshPopularSnapshotResult.LOCK_LOST
        stringRedisTemplate.opsForValue().get(lockKey) shouldBe nextOwner
        bean(PopularSnapshotRepository::class.java).find()?.items?.map { item -> item.productId } shouldBe
            listOf(103L, 101L, 102L)
    }

    @Test
    fun `지터만 넣은 캐시는 키 하나가 만료되면 요청 수만큼 갱신하고 우리 구성은 한 번만 갱신한다`() {
        val jitterOnlyCalls = listOf(Duration.ZERO, Duration.ofSeconds(5)).map { jitter -> jitterOnlyLoads(jitter) }
        publishSnapshot()
        TestClock.advance(SOFT_EXPIRED)
        orderStub.lookupRequests.clear()
        val gate = CountDownLatch(1)
        orderStub.lookupGate = gate

        concurrently(REQUESTS) { getPopularProductsService(query) }
        eventually {
            getPopularProductsService(query)
            orderStub.lookupRequests.size shouldBe 1
        }
        gate.countDown()
        eventually { getPopularProductsService(query).stale shouldBe false }

        println("갱신 호출 수 [가정: 동시 요청 $REQUESTS 개, 한 키]")
        println("  지터 0초만:  ${jitterOnlyCalls[0]}")
        println("  지터 5초만:  ${jitterOnlyCalls[1]}")
        println("  논리 만료 + 단일 비행 + 락 + 로컬 캐시: ${orderStub.lookupRequests.size}")
        jitterOnlyCalls shouldBe listOf(REQUESTS, REQUESTS)
        orderStub.lookupRequests.size shouldBe 1
    }

    @Test
    fun `로컬 캐시는 요청이 몰려도 Redis 스냅샷 읽기를 로컬 TTL당 한 번 안팎으로 줄인다`() {
        publishSnapshot()
        clearLocalCache()
        CatalogEnv.rankingRedis.execInContainer("redis-cli", "CONFIG", "RESETSTAT")
        val startedAt = System.nanoTime()

        repeat(REQUESTS * 5) { getPopularProductsService(query) }

        val elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt)
        val snapshotReads = redisCommandCalls("hgetall")
        println("스냅샷 읽기 요청 ${REQUESTS * 5}회, 경과 ${elapsedMillis}ms, Redis HGETALL $snapshotReads 회")
        snapshotReads.toInt() shouldBeLessThanOrEqual (elapsedMillis / LOCAL_TTL_MILLIS + 2).toInt()
    }

    private fun servedStaleness(): Boolean? {
        try {
            return getPopularProductsService(query).stale
        } catch (ignored: PopularUnavailableException) {
            return null
        }
    }

    private fun publishSnapshot() {
        orderStub.product(101)
        orderStub.product(102)
        markReady()
        apply(items = listOf(101L to 5L, 102L to 3L))
        refreshPopularSnapshotService() shouldBe RefreshPopularSnapshotResult.REFRESHED
        orderStub.lookupRequests.clear()
        clearLocalCache()
    }

    private fun otherServerHandler(): PopularSnapshotRefreshHandler {
        return PopularSnapshotRefreshHandler(
            rankingLockPort = bean(RankingLockPort::class.java),
            rankingBucketRepository = bean(RankingBucketRepository::class.java),
            rankingRebuildRepository = bean(RankingRebuildRepository::class.java),
            popularSnapshotRepository = bean(PopularSnapshotRepository::class.java),
            productStatusPort = bean(ProductStatusPort::class.java),
            rankingPolicy = rankingPolicy,
            clock = bean(Clock::class.java),
        )
    }

    private fun jitterOnlyLoads(jitter: Duration): Int {
        val loads = AtomicInteger()
        val arrivals = CountDownLatch(REQUESTS)
        val cache = JitterOnlyCache(clock = Clock.systemUTC(), ttl = Duration.ofSeconds(10), jitter = jitter) {
            loads.incrementAndGet()
            arrivals.countDown()
            arrivals.await(LOAD_WAIT_SECONDS, TimeUnit.SECONDS)
            "snapshot"
        }
        concurrently(REQUESTS) { cache.get() }
        return loads.get()
    }

    companion object {
        private const val REQUESTS = 200
        private const val LOAD_WAIT_SECONDS = 20L
        private const val FUTURE_TIMEOUT_SECONDS = 30L
        private const val LOCAL_TTL_MILLIS = 100L
        private val SOFT_EXPIRED = Duration.ofSeconds(11)
        private val HARD_EXPIRED = Duration.ofSeconds(60)
    }
}
