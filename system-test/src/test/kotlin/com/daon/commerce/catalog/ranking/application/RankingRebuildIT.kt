package com.daon.commerce.catalog.ranking.application

import com.daon.commerce.catalog.ranking.application.dto.PopularProductsQuery
import com.daon.commerce.catalog.ranking.application.dto.RebuildRankingCommand
import com.daon.commerce.catalog.ranking.application.dto.RebuildRankingResult
import com.daon.commerce.catalog.ranking.application.dto.RefreshPopularSnapshotResult
import com.daon.commerce.catalog.ranking.application.port.RankingLockPort
import com.daon.commerce.catalog.ranking.application.port.RankingRebuildRepository
import com.daon.commerce.catalog.ranking.domain.ApplyOutcome
import com.daon.commerce.catalog.ranking.domain.PublishOutcome
import com.daon.commerce.catalog.ranking.domain.RankingLockName
import com.daon.commerce.catalog.ranking.domain.SaleDirection
import com.daon.commerce.catalog.ranking.domain.SoldItem
import com.daon.commerce.catalog.ranking.infra.redis.RankingKeys
import com.daon.commerce.system.support.AbstractRankingTest
import com.daon.commerce.system.support.CatalogEnv
import com.daon.commerce.system.support.OrderRankingStub.StubOrder
import com.daon.commerce.system.support.RankingEnv
import com.daon.commerce.system.support.TestClock
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.longs.shouldBeGreaterThan
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.temporal.ChronoUnit
import java.util.concurrent.TimeUnit
import kotlin.math.abs

class RankingRebuildIT : AbstractRankingTest() {
    @BeforeEach
    fun moveIntoBucket() {
        TestClock.advance(Duration.ofMinutes(30))
    }

    @Test
    fun `재구축은 DB 집계로 버킷 24개를 채워 라이브 점수를 교체하고 진행 표시와 임시 키를 남기지 않는다`() {
        order("a1", hoursAgo = 0, 101L to 3L, 102L to 1L)
        order("a2", hoursAgo = 2, 101L to 5L)
        order("a3", hoursAgo = 23, 103L to 4L)
        apply(items = listOf(999L to 7L))
        apply(paidAt = TestClock.instant().minus(Duration.ofHours(2)), items = listOf(101L to 100L))

        rebuildRankingService(RebuildRankingCommand()) shouldBe RebuildRankingResult.REBUILT

        rankingPolicy.window.bucketsAt(TestClock.instant()).forEach { bucket ->
            bucketScores(bucket) shouldBe expectedScores(bucket)
        }
        scores() shouldBe mapOf(101L to 8L, 102L to 1L, 103L to 4L)
        bean(RankingRebuildRepository::class.java).readyAt().shouldNotBeNull()
        stringRedisTemplate.keys("${RankingKeys.TEMPORARY_PREFIX}*").shouldBeEmpty()
        stringRedisTemplate.hasKey(RankingKeys.REBUILDING) shouldBe false
        stringRedisTemplate.hasKey(RankingKeys.lock(RankingLockName.REBUILD)) shouldBe false
        stringRedisTemplate.keys("${RankingKeys.PREFIX}bucket:*").orEmpty().forEach { key ->
            stringRedisTemplate.getExpire(key, TimeUnit.MILLISECONDS) shouldBeGreaterThan 0L
        }
    }

    @Test
    fun `Redis를 비워도 재구축 뒤 DB 집계와 같은 상품별 점수와 순위로 수렴한다`() {
        orderStub.product(101)
        orderStub.product(102)
        orderStub.product(103)
        markReady()
        order("a1", hoursAgo = 0, 101L to 3L, 102L to 1L)
        order("a2", hoursAgo = 2, 101L to 5L, 103L to 6L)
        order("a3", hoursAgo = 9, 102L to 9L)
        orderStub.orders.forEach { stubOrder ->
            apply(
                eventId = stubOrder.attemptId,
                paidAt = stubOrder.approvedAt,
                items = stubOrder.items.map { item -> item.productId to item.quantity },
            )
        }
        scores() shouldBe mapOf(101L to 8L, 102L to 10L, 103L to 6L)

        flushRedis()
        refreshPopularSnapshotService() shouldBe RefreshPopularSnapshotResult.NOT_READY
        rebuildRankingService(RebuildRankingCommand(requireDue = true)) shouldBe RebuildRankingResult.REBUILT

        scores() shouldBe mapOf(101L to 8L, 102L to 10L, 103L to 6L)
        refreshPopularSnapshotService() shouldBe RefreshPopularSnapshotResult.REFRESHED
        getPopularProductsService(PopularProductsQuery(limit = 10))
            .items
            .map { item -> item.productId } shouldBe listOf(102L, 101L, 103L)
    }

    @Test
    fun `재구축 중 들어온 사건은 라이브와 임시 세대에 이중 기록돼 교체 뒤에도 한 번씩만 반영된다`() {
        order("a1", hoursAgo = 0, 101L to 3L)
        order("a2", hoursAgo = 2, 101L to 5L)
        val paidSoldAt = TestClock.instant().minus(Duration.ofHours(2))
        var liveBucketDuringRun: Map<Long, Long> = emptyMap()
        var duplicateOutcome: ApplyOutcome? = null
        orderStub.onSalesRequest = { requestNumber ->
            if (requestNumber == 1) {
                TestClock.advance(Duration.ofSeconds(2))
                apply(eventId = "live-sold", items = listOf(101L to 1L))
                apply(
                    eventId = "live-canceled",
                    direction = SaleDirection.CANCELED,
                    paidAt = paidSoldAt,
                    items = listOf(101L to 2L),
                )
                liveBucketDuringRun = bucketScores(currentBucket())
                duplicateOutcome = apply(eventId = "live-sold", items = listOf(101L to 1L))
            }
        }

        rebuildRankingService(RebuildRankingCommand()) shouldBe RebuildRankingResult.REBUILT

        liveBucketDuringRun shouldBe mapOf(101L to 1L)
        duplicateOutcome shouldBe ApplyOutcome.DUPLICATE
        bucketScores(currentBucket()) shouldBe mapOf(101L to 4L)
        bucketScores(rankingPolicy.window.bucketOf(paidSoldAt)) shouldBe mapOf(101L to 3L)
        apply(eventId = "live-sold", items = listOf(101L to 1L)) shouldBe ApplyOutcome.DUPLICATE
        apply(eventId = "live-after", items = listOf(101L to 1L)) shouldBe ApplyOutcome.APPLIED
        bucketScores(currentBucket()) shouldBe mapOf(101L to 5L)
    }

    @Test
    fun `임시 키에는 실행 ID가 붙고 생성 때 만료 시각이 걸려 있다`() {
        order("a1", hoursAgo = 0, 101L to 3L)
        order("a2", hoursAgo = 1, 102L to 2L)
        var runId: String? = null
        var temporaryKeys: Set<String> = emptySet()
        var lifetimes: List<Long> = emptyList()
        orderStub.onSalesRequest = { requestNumber ->
            if (requestNumber == 3) {
                runId = stringRedisTemplate.opsForValue().get(RankingKeys.REBUILDING)
                temporaryKeys = stringRedisTemplate.keys("${RankingKeys.TEMPORARY_PREFIX}*").orEmpty()
                lifetimes = temporaryKeys.map { key -> stringRedisTemplate.getExpire(key, TimeUnit.MILLISECONDS) }
            }
        }

        rebuildRankingService(RebuildRankingCommand()) shouldBe RebuildRankingResult.REBUILT

        val observedRunId = checkNotNull(runId)
        temporaryKeys shouldHaveSize 2
        temporaryKeys.forEach { key -> key shouldContain observedRunId }
        lifetimes.forEach { lifetime -> lifetime shouldBeGreaterThan 0L }
    }

    @Test
    fun `재구축이 실패하면 임시 키와 진행 표시를 지우고 기존 점수는 그대로 두며 준비 상태도 만들지 않는다`() {
        order("a1", hoursAgo = 0, 101L to 3L)
        order("a2", hoursAgo = 1, 102L to 2L)
        apply(items = listOf(999L to 7L))
        orderStub.onSalesRequest = { requestNumber ->
            if (requestNumber == 3) {
                orderStub.salesStatus = 500
            }
        }

        rebuildRankingService(RebuildRankingCommand()) shouldBe RebuildRankingResult.FAILED

        bucketScores(currentBucket()) shouldBe mapOf(999L to 7L)
        bean(RankingRebuildRepository::class.java).readyAt().shouldBeNull()
        stringRedisTemplate.keys("${RankingKeys.TEMPORARY_PREFIX}*").shouldBeEmpty()
        stringRedisTemplate.hasKey(RankingKeys.REBUILDING) shouldBe false
        stringRedisTemplate.hasKey(RankingKeys.lock(RankingLockName.REBUILD)) shouldBe false
    }

    @Test
    fun `교체 직전에 락을 잃으면 교체하지 않고 임시 키를 지운다`() {
        order("a1", hoursAgo = 0, 101L to 3L)
        apply(items = listOf(999L to 7L))
        orderStub.onSalesRequest = { requestNumber ->
            if (requestNumber == rankingPolicy.window.bucketCount) {
                stringRedisTemplate.delete(RankingKeys.lock(RankingLockName.REBUILD))
            }
        }

        rebuildRankingService(RebuildRankingCommand()) shouldBe RebuildRankingResult.FAILED

        bucketScores(currentBucket()) shouldBe mapOf(999L to 7L)
        bean(RankingRebuildRepository::class.java).readyAt().shouldBeNull()
        stringRedisTemplate.keys("${RankingKeys.TEMPORARY_PREFIX}*").shouldBeEmpty()
        stringRedisTemplate.hasKey(RankingKeys.REBUILDING) shouldBe false
    }

    @Test
    fun `락이 만료돼 교체가 거절되면 어느 버킷도 바뀌지 않고 이전 준비 시각도 그대로다`() {
        markReady()
        val previousReadyAt = checkNotNull(bean(RankingRebuildRepository::class.java).readyAt())
        order("a1", hoursAgo = 0, 101L to 3L)
        order("a2", hoursAgo = 2, 102L to 4L)
        order("a3", hoursAgo = 5, 103L to 5L)
        apply(items = listOf(901L to 7L))
        apply(paidAt = TestClock.instant().minus(Duration.ofHours(2)), items = listOf(902L to 8L))
        apply(paidAt = TestClock.instant().minus(Duration.ofHours(5)), items = listOf(903L to 9L))
        val buckets = rankingPolicy.window.bucketsAt(TestClock.instant())
        val liveBefore = buckets.associateWith { bucket -> bucketScores(bucket) }
        TestClock.advance(Duration.ofMinutes(1))
        orderStub.salesRequests.clear()
        orderStub.onSalesRequest = { requestNumber ->
            if (requestNumber == buckets.size) {
                stringRedisTemplate.delete(RankingKeys.lock(RankingLockName.REBUILD))
            }
        }

        rebuildRankingService(RebuildRankingCommand()) shouldBe RebuildRankingResult.FAILED

        buckets.associateWith { bucket -> bucketScores(bucket) } shouldBe liveBefore
        bean(RankingRebuildRepository::class.java).readyAt() shouldBe previousReadyAt
        stringRedisTemplate.keys("${RankingKeys.TEMPORARY_PREFIX}*").shouldBeEmpty()
        stringRedisTemplate.hasKey(RankingKeys.REBUILDING) shouldBe false
    }

    @Test
    fun `락을 잃은 사이 다른 재구축이 시작됐으면 이전 실행의 교체는 거절되고 새 실행의 표시를 지우지 않는다`() {
        val repository = bean(RankingRebuildRepository::class.java)
        val lockPort = bean(RankingLockPort::class.java)
        val buckets = rankingPolicy.window.bucketsAt(TestClock.instant())
        apply(items = listOf(901L to 7L))
        val firstToken = checkNotNull(lockPort.acquire(RankingLockName.REBUILD, Duration.ofSeconds(30)))
        repository.begin(runId = "first-run", lockToken = firstToken) shouldBe true
        repository.addPage("first-run", buckets.last(), listOf(SoldItem(productId = 101L, quantity = 3L))) shouldBe true
        stringRedisTemplate.delete(RankingKeys.lock(RankingLockName.REBUILD))
        val secondToken = checkNotNull(lockPort.acquire(RankingLockName.REBUILD, Duration.ofSeconds(30)))
        repository.begin(runId = "second-run", lockToken = secondToken) shouldBe true

        repository.publish(
            runId = "first-run",
            lockToken = firstToken,
            buckets = buckets,
            now = TestClock.instant(),
        ) shouldBe PublishOutcome.REJECTED
        repository.discard(runId = "first-run", buckets = buckets)

        bucketScores(currentBucket()) shouldBe mapOf(901L to 7L)
        repository.readyAt().shouldBeNull()
        stringRedisTemplate.opsForValue().get(RankingKeys.REBUILDING) shouldBe "second-run"
    }

    @Test
    fun `교체는 락 확인부터 준비 시각 기록까지 Redis 스크립트 한 번으로 실행한다`() {
        markReady()
        val repository = bean(RankingRebuildRepository::class.java)
        val buckets = rankingPolicy.window.bucketsAt(TestClock.instant())
        val token = checkNotNull(
            bean(RankingLockPort::class.java).acquire(RankingLockName.REBUILD, Duration.ofSeconds(30)),
        )
        repository.begin(runId = "single-run", lockToken = token) shouldBe true
        repository.addPage("single-run", buckets.last(), listOf(SoldItem(productId = 101L, quantity = 3L))) shouldBe
            true
        CatalogEnv.rankingRedis.execInContainer("redis-cli", "CONFIG", "RESETSTAT")

        repository.publish(
            runId = "single-run",
            lockToken = token,
            buckets = buckets,
            now = TestClock.instant(),
        ) shouldBe PublishOutcome.PUBLISHED

        redisCommandCalls("evalsha") shouldBe 1L
        scores() shouldBe mapOf(101L to 3L)
        repository.readyAt() shouldBe TestClock.instant().truncatedTo(ChronoUnit.MILLIS)
        stringRedisTemplate.hasKey(RankingKeys.REBUILDING) shouldBe false
    }

    @Test
    fun `집계가 빈 버킷은 교체 때 대상 키를 지운다`() {
        order("a1", hoursAgo = 0, 101L to 3L)
        val emptyBucketAt = TestClock.instant().minus(Duration.ofHours(3))
        apply(paidAt = emptyBucketAt, items = listOf(500L to 2L))
        stringRedisTemplate.hasKey(RankingKeys.bucket(rankingPolicy.window.bucketOf(emptyBucketAt))) shouldBe true

        rebuildRankingService(RebuildRankingCommand()) shouldBe RebuildRankingResult.REBUILT

        stringRedisTemplate.hasKey(RankingKeys.bucket(rankingPolicy.window.bucketOf(emptyBucketAt))) shouldBe false
        scores() shouldBe mapOf(101L to 3L)
    }

    @Test
    fun `정기 실행은 준비된 적이 없으면 바로 하고 주기 전에는 건너뛰며 주기가 지나면 다시 한다`() {
        rebuildRankingService(RebuildRankingCommand(requireDue = true)) shouldBe RebuildRankingResult.REBUILT
        rebuildRankingService(RebuildRankingCommand(requireDue = true)) shouldBe RebuildRankingResult.NOT_DUE

        TestClock.advance(Duration.ofMinutes(61))

        rebuildRankingService(RebuildRankingCommand(requireDue = true)) shouldBe RebuildRankingResult.REBUILT
    }

    @Test
    fun `이미 재구축이 도는 중이면 두 번째 실행은 시작하지 않는다`() {
        val token = bean(RankingLockPort::class.java).acquire(RankingLockName.REBUILD, Duration.ofSeconds(30))
        checkNotNull(token)

        rebuildRankingService(RebuildRankingCommand()) shouldBe RebuildRankingResult.LOCK_NOT_ACQUIRED
        orderStub.salesRequests.shouldBeEmpty()

        bean(RankingLockPort::class.java).release(RankingLockName.REBUILD, token)

        rebuildRankingService(RebuildRankingCommand()) shouldBe RebuildRankingResult.REBUILT
    }

    @Test
    fun `재구축에 걸친 사건이 적으면 상품별 점수 오차는 1퍼센트 안이다`() {
        (1..100).forEach { index -> order("bulk-$index", hoursAgo = 1, 101L to 10L, 102L to 4L) }
        val overlapped = orderStub.orders.take(3)
        orderStub.onSalesRequest = { requestNumber ->
            if (requestNumber == 1) {
                overlapped.forEach { stubOrder ->
                    apply(
                        eventId = "overlap-${stubOrder.attemptId}",
                        paidAt = stubOrder.approvedAt,
                        items = listOf(101L to 1L),
                    )
                }
            }
        }

        rebuildRankingService(RebuildRankingCommand()) shouldBe RebuildRankingResult.REBUILT

        val truth = mapOf(101L to 1_000L, 102L to 400L)
        truth.forEach { (productId, expected) ->
            val actual = scores().getValue(productId)
            println("상품 $productId DB $expected Redis $actual 오차 ${abs(actual - expected) * 100.0 / expected}%")
            (abs(actual - expected).toDouble() / expected <= MAX_RELATIVE_ERROR) shouldBe true
        }
    }

    private fun order(
        attemptId: String,
        hoursAgo: Long,
        vararg items: Pair<Long, Long>,
    ) {
        val approvedAt = TestClock.instant().minus(Duration.ofHours(hoursAgo)).minusSeconds(ORDER_SECONDS_BEFORE)
        orderStub.orders += StubOrder(
            attemptId = attemptId,
            approvedAt = approvedAt,
            items = items.map { (productId, quantity) -> SoldItem(productId = productId, quantity = quantity) },
        )
    }

    private fun expectedScores(bucket: Long): Map<Long, Long> {
        return orderStub.orders
            .filter { stubOrder -> rankingPolicy.window.bucketOf(stubOrder.approvedAt) == bucket }
            .flatMap { stubOrder -> stubOrder.items }
            .groupBy { item -> item.productId }
            .mapValues { (_, items) -> items.sumOf { item -> item.quantity } }
    }

    private fun flushRedis() {
        RankingEnv.flushRedis()
    }

    companion object {
        private const val ORDER_SECONDS_BEFORE = 60L
        private const val MAX_RELATIVE_ERROR = 0.01
    }
}
