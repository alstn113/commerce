package com.commerce.catalog.ranking.infra

import com.commerce.catalog.CatalogIntegrationTest
import com.commerce.catalog.ranking.application.RankingBucketRepository
import com.commerce.catalog.ranking.application.exception.InvalidOrderSaleException
import com.commerce.catalog.ranking.domain.ApplyOutcome
import com.commerce.catalog.ranking.domain.SaleDirection
import com.commerce.catalog.ranking.infra.redis.RankingKeys
import com.commerce.support.Containers
import com.commerce.support.TestClock
import com.commerce.support.valkeyCli
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.longs.shouldBeBetween
import io.kotest.matchers.longs.shouldBeGreaterThan
import io.kotest.matchers.maps.shouldBeEmpty
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.UUID
import java.util.concurrent.TimeUnit

class RankingLuaIT : CatalogIntegrationTest() {
    @Test
    fun `같은 사건을 여러 번 받아도 점수는 한 번만 오른다`() {
        val eventId = UUID.randomUUID().toString()

        applyOrderEvent(eventId = eventId, items = listOf(101L to 2L)) shouldBe ApplyOutcome.APPLIED
        applyOrderEvent(eventId = eventId, items = listOf(101L to 2L)) shouldBe ApplyOutcome.DUPLICATE
        applyOrderEvent(eventId = eventId, items = listOf(101L to 2L)) shouldBe ApplyOutcome.DUPLICATE

        scores() shouldBe mapOf(101L to 2L)
    }

    @Test
    fun `같은 사건을 동시에 반영해도 한 번만 오른다`() {
        val eventId = UUID.randomUUID().toString()

        val outcomes = concurrently(8) { applyOrderEvent(eventId = eventId, items = listOf(101L to 3L, 102L to 1L)) }

        outcomes.count { outcome -> outcome == ApplyOutcome.APPLIED } shouldBe 1
        outcomes.count { outcome -> outcome == ApplyOutcome.DUPLICATE } shouldBe 7
        scores() shouldBe mapOf(101L to 3L, 102L to 1L)
    }

    @Test
    fun `취소가 결제보다 먼저 와도 부호 있는 증감을 보존해 결제가 오면 0으로 돌아온다`() {
        applyOrderEvent(direction = SaleDirection.CANCELED, items = listOf(101L to 2L))

        bucketScores(currentBucket()) shouldBe mapOf(101L to -2L)
        scores().shouldBeEmpty()

        applyOrderEvent(direction = SaleDirection.SOLD, items = listOf(101L to 2L))

        bucketScores(currentBucket()) shouldBe mapOf(101L to 0L)
        scores().shouldBeEmpty()
    }

    @Test
    fun `부분 취소는 취소한 상품과 수량만큼만 줄이고 남은 수량은 그대로다`() {
        applyOrderEvent(items = listOf(101L to 5L, 102L to 3L))
        applyOrderEvent(direction = SaleDirection.CANCELED, items = listOf(101L to 2L))

        scores() shouldBe mapOf(101L to 3L, 102L to 3L)

        applyOrderEvent(direction = SaleDirection.CANCELED, items = listOf(101L to 3L, 102L to 3L))

        scores().shouldBeEmpty()
    }

    @Test
    fun `취소는 주문이 결제된 버킷을 줄이고 창 밖 버킷의 취소는 건너뛴다`() {
        val paidAt = TestClock.instant().minus(Duration.ofHours(3))
        applyOrderEvent(paidAt = paidAt, items = listOf(101L to 4L))
        applyOrderEvent(direction = SaleDirection.CANCELED, paidAt = paidAt, items = listOf(101L to 1L))

        bucketScores(rankingPolicy.window.bucketOf(paidAt)) shouldBe mapOf(101L to 3L)
        bucketScores(currentBucket()).shouldBeEmpty()

        val outsideWindow = TestClock.instant().minus(Duration.ofHours(24))
        applyOrderEvent(direction = SaleDirection.CANCELED, paidAt = outsideWindow, items = listOf(101L to 1L)) shouldBe
            ApplyOutcome.EXPIRED_BUCKET
    }

    @Test
    fun `창을 벗어난 버킷의 사건은 키를 하나도 만들지 않고 건너뛴다`() {
        val outcome =
            applyOrderEvent(paidAt = TestClock.instant().minus(Duration.ofHours(24)), items = listOf(101L to 1L))

        outcome shouldBe ApplyOutcome.EXPIRED_BUCKET
        stringRedisTemplate.keys("${RankingKeys.PREFIX}*").shouldBeEmpty()
    }

    @Test
    fun `창의 가장 오래된 버킷은 받아들인다`() {
        val oldest = TestClock.instant().minus(Duration.ofHours(23))

        applyOrderEvent(paidAt = oldest, items = listOf(101L to 1L)) shouldBe ApplyOutcome.APPLIED

        bucketScores(rankingPolicy.window.bucketOf(oldest)) shouldBe mapOf(101L to 1L)
    }

    @Test
    fun `랭킹 키는 모두 랭킹 접두와 만료 시각을 가지고 쿠폰 Redis에는 하나도 없다`() {
        applyOrderEvent(items = listOf(101L to 1L))
        applyOrderEvent(paidAt = TestClock.instant().minus(Duration.ofHours(5)), items = listOf(102L to 1L))

        val keys = stringRedisTemplate.keys("*").orEmpty()

        keys.size shouldBe 4
        Containers.valkey.valkeyCli("KEYS", "catalog:ranking*").isBlank() shouldBe true
        keys.forEach { key ->
            key.startsWith(RankingKeys.PREFIX) shouldBe true
            stringRedisTemplate.getExpire(key, TimeUnit.MILLISECONDS).shouldBeGreaterThan(0L)
        }
    }

    @Test
    fun `버킷과 중복 제거 키의 수명은 창을 벗어난 뒤 한 시간까지다`() {
        val eventId = UUID.randomUUID().toString()
        applyOrderEvent(eventId = eventId, items = listOf(101L to 1L))
        val untilExpiry = Duration.between(TestClock.instant(), rankingPolicy.window.expiresAt(currentBucket()))

        val bucketTtl = stringRedisTemplate.getExpire(RankingKeys.bucket(currentBucket()), TimeUnit.MILLISECONDS)
        val appliedTtl = stringRedisTemplate.getExpire(RankingKeys.applied(eventId), TimeUnit.MILLISECONDS)

        bucketTtl.shouldBeBetween(untilExpiry.toMillis() - TTL_TOLERANCE_MILLIS, untilExpiry.toMillis())
        appliedTtl.shouldBeBetween(untilExpiry.toMillis() - TTL_TOLERANCE_MILLIS, untilExpiry.toMillis())
        (untilExpiry > Duration.ofHours(24)) shouldBe true
    }

    @Test
    fun `시계가 조금 앞선 결제 시각은 현재 버킷에 반영하고 많이 앞서면 거절한다`() {
        applyOrderEvent(paidAt = TestClock.instant().plus(Duration.ofMinutes(4)), items = listOf(101L to 1L))

        bucketScores(currentBucket()) shouldBe mapOf(101L to 1L)

        shouldThrow<InvalidOrderSaleException> {
            applyOrderEvent(paidAt = TestClock.instant().plus(Duration.ofMinutes(6)), items = listOf(102L to 1L))
        }
        bucketScores(currentBucket()) shouldBe mapOf(101L to 1L)
    }

    @Test
    fun `버킷 키의 타입이 틀리면 중복 제거 키와 다른 품목을 쓰지 않고 거절한다`() {
        val eventId = UUID.randomUUID().toString()
        stringRedisTemplate.opsForValue().set(RankingKeys.bucket(currentBucket()), "not-a-zset")

        shouldThrow<InvalidOrderSaleException> {
            applyOrderEvent(eventId = eventId, items = listOf(101L to 1L, 102L to 1L))
        }

        stringRedisTemplate.opsForValue().get(RankingKeys.bucket(currentBucket())) shouldBe "not-a-zset"
        stringRedisTemplate.hasKey(RankingKeys.applied(eventId)) shouldBe false
    }

    @Test
    fun `중복 제거 키의 타입이 틀려도 점수를 바꾸지 않고 거절한다`() {
        val eventId = UUID.randomUUID().toString()
        stringRedisTemplate.opsForHash<String, String>().put(RankingKeys.applied(eventId), "field", "value")

        shouldThrow<InvalidOrderSaleException> { applyOrderEvent(eventId = eventId, items = listOf(101L to 1L)) }

        stringRedisTemplate.hasKey(RankingKeys.bucket(currentBucket())) shouldBe false
    }

    @Test
    fun `수량이 1보다 작은 품목은 어떤 키도 쓰지 않고 거절한다`() {
        val eventId = UUID.randomUUID().toString()

        shouldThrow<InvalidOrderSaleException> {
            applyOrderEvent(
                eventId = eventId,
                items = listOf(
                    101L to 1L,
                    102L to 0L,
                ),
            )
        }

        stringRedisTemplate.keys("${RankingKeys.PREFIX}*").shouldBeEmpty()
    }

    @Test
    fun `후보 합산은 점수 내림차순이고 동률은 상품 ID 오름차순이며 점수가 0 이하인 상품은 뺀다`() {
        applyOrderEvent(items = listOf(5L to 10L, 30L to 4L, 9L to 4L, 100L to 4L, 7L to 1L, 8L to 2L))
        applyOrderEvent(direction = SaleDirection.CANCELED, items = listOf(8L to 2L))

        val candidates = bean(RankingBucketRepository::class.java)
            .topCandidates(rankingPolicy.window.bucketsAt(TestClock.instant()), 4)

        candidates.map { candidate -> candidate.productId } shouldBe listOf(5L, 9L, 30L, 100L)
        candidates.map { candidate -> candidate.score } shouldBe listOf(10L, 4L, 4L, 4L)
    }

    @Test
    fun `여러 버킷의 점수는 후보 합산에서 상품별로 더해진다`() {
        applyOrderEvent(paidAt = TestClock.instant().minus(Duration.ofHours(2)), items = listOf(101L to 3L))
        applyOrderEvent(paidAt = TestClock.instant().minus(Duration.ofHours(1)), items = listOf(101L to 4L, 102L to 6L))
        applyOrderEvent(items = listOf(101L to 2L))

        val candidates = bean(RankingBucketRepository::class.java)
            .topCandidates(rankingPolicy.window.bucketsAt(TestClock.instant()), 10)

        candidates.associate { candidate -> candidate.productId to candidate.score } shouldBe
            mapOf(101L to 9L, 102L to 6L)
        stringRedisTemplate.keys("${RankingKeys.PREFIX}union:*").shouldBeEmpty()
    }

    companion object {
        private const val TTL_TOLERANCE_MILLIS = 5_000L
    }
}
