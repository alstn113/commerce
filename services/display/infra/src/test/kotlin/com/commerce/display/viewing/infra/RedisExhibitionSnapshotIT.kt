package com.commerce.display.viewing.infra

import com.commerce.display.viewing.application.exception.SnapshotTooLargeException
import com.commerce.display.viewing.domain.ExhibitionSnapshot
import com.commerce.display.viewing.domain.SnapshotItem
import com.commerce.display.viewing.domain.SnapshotSaveOutcome
import com.commerce.display.viewing.domain.SnapshotSection
import com.commerce.display.viewing.infra.cache.ExhibitionSnapshotAdapter
import com.commerce.display.viewing.infra.cache.LocalExhibitionSnapshotCache
import com.commerce.display.viewing.infra.redis.ExhibitionRedisKeys
import com.commerce.display.viewing.infra.redis.RedisExhibitionSnapshotStore
import com.commerce.support.Containers
import com.commerce.support.valkeyCli
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import java.time.Duration
import java.time.Instant
import java.util.concurrent.TimeUnit

@SpringBootTest(classes = [DisplayInfraTestApplication::class], webEnvironment = SpringBootTest.WebEnvironment.NONE)
class RedisExhibitionSnapshotIT {
    @Autowired lateinit var redisExhibitionSnapshotStore: RedisExhibitionSnapshotStore

    @Autowired lateinit var exhibitionSnapshotAdapter: ExhibitionSnapshotAdapter

    @Autowired lateinit var stringRedisTemplate: StringRedisTemplate

    @Autowired lateinit var localExhibitionSnapshotCache: LocalExhibitionSnapshotCache

    @BeforeEach
    fun clean() {
        Containers.valkey.valkeyCli("FLUSHALL")
        localExhibitionSnapshotCache.clear()
    }

    @Test
    fun `저장한 값을 그대로 읽고 만료는 125초다`() {
        val snapshot = snapshotOf(version = 7)

        redisExhibitionSnapshotStore.save(snapshot, redisExhibitionSnapshotStore.encode(snapshot)) shouldBe
            SnapshotSaveOutcome.SAVED

        redisExhibitionSnapshotStore.find(1) shouldBe snapshot
        val ttl = stringRedisTemplate.getExpire(ExhibitionRedisKeys.snapshot(1), TimeUnit.MILLISECONDS)
        (ttl in 100_000..125_000) shouldBe true
    }

    @Test
    fun `낮은 버전은 높은 버전을 덮지 못하고 높은 버전은 덮는다`() {
        save(snapshotOf(version = 8))

        save(snapshotOf(version = 7, observedAt = OBSERVED_AT.plusSeconds(60))) shouldBe
            SnapshotSaveOutcome.NEWER_EXISTS
        redisExhibitionSnapshotStore.find(1)?.version shouldBe 8

        save(snapshotOf(version = 9, observedAt = OBSERVED_AT.minusSeconds(60))) shouldBe SnapshotSaveOutcome.SAVED
        redisExhibitionSnapshotStore.find(1)?.version shouldBe 9
    }

    @Test
    fun `같은 버전은 더 늦게 관측한 값만 덮고 같은 관측 시각은 덮지 않는다`() {
        save(snapshotOf(version = 7))

        save(snapshotOf(version = 7)) shouldBe SnapshotSaveOutcome.NEWER_EXISTS
        save(snapshotOf(version = 7, observedAt = OBSERVED_AT.minusSeconds(1))) shouldBe
            SnapshotSaveOutcome.NEWER_EXISTS
        save(snapshotOf(version = 7, observedAt = OBSERVED_AT.plusSeconds(1))) shouldBe SnapshotSaveOutcome.SAVED
        redisExhibitionSnapshotStore.find(1)?.observedAt shouldBe OBSERVED_AT.plusSeconds(1)
    }

    @Test
    fun `키가 사라지면 비교 상대가 없어 낮은 버전도 들어가지만 어댑터의 로컬 값은 높은 버전을 지킨다`() {
        exhibitionSnapshotAdapter.save(snapshotOf(version = 8))
        stringRedisTemplate.delete(ExhibitionRedisKeys.snapshot(1))

        exhibitionSnapshotAdapter.save(snapshotOf(version = 7, observedAt = OBSERVED_AT.plusSeconds(5))) shouldBe
            SnapshotSaveOutcome.SAVED

        redisExhibitionSnapshotStore.find(1)?.version shouldBe 7
        exhibitionSnapshotAdapter.findLocal(1)?.version shouldBe 8
    }

    @Test
    fun `다른 서버가 먼저 올린 더 높은 버전이 있으면 어댑터는 거부된 낮은 버전을 로컬에 넣지 않는다`() {
        save(snapshotOf(version = 8))

        exhibitionSnapshotAdapter.save(snapshotOf(version = 7, observedAt = OBSERVED_AT.plusSeconds(60))) shouldBe
            SnapshotSaveOutcome.NEWER_EXISTS

        exhibitionSnapshotAdapter.findLocal(1) shouldBe null
        redisExhibitionSnapshotStore.find(1)?.version shouldBe 8
    }

    @Test
    fun `공유 값을 읽으면 로컬에도 넣는다`() {
        save(snapshotOf(version = 7))
        exhibitionSnapshotAdapter.findLocal(1) shouldBe null

        exhibitionSnapshotAdapter.findShared(1)?.version shouldBe 7

        exhibitionSnapshotAdapter.findLocal(1)?.version shouldBe 7
    }

    @Test
    fun `128KB를 넘는 값은 저장하지 않고 예외다`() {
        val huge = snapshotOf(version = 7, itemCount = HUGE_ITEM_COUNT)

        shouldThrow<SnapshotTooLargeException> { exhibitionSnapshotAdapter.save(huge) }

        redisExhibitionSnapshotStore.find(1) shouldBe null
        exhibitionSnapshotAdapter.findLocal(1) shouldBe null
    }

    @Test
    fun `읽을 수 없는 본문은 미스로 본다`() {
        stringRedisTemplate
            .opsForHash<String, String>()
            .putAll(
                ExhibitionRedisKeys.snapshot(1),
                mapOf("version" to "7", "observedAt" to "1", "softUntil" to "2", "body" to "{broken"),
            )

        redisExhibitionSnapshotStore.find(1) shouldBe null
    }

    private fun save(snapshot: ExhibitionSnapshot): SnapshotSaveOutcome {
        return redisExhibitionSnapshotStore.save(snapshot, redisExhibitionSnapshotStore.encode(snapshot))
    }

    private fun snapshotOf(version: Long, observedAt: Instant = OBSERVED_AT, itemCount: Int = 3): ExhibitionSnapshot {
        return ExhibitionSnapshot(
            exhibitionId = 1,
            title = "겨울 맞이 기획전",
            startAt = Instant.parse("2026-12-01T00:00:00Z"),
            endAt = Instant.parse("2026-12-15T00:00:00Z"),
            version = version,
            observedAt = observedAt,
            softUntil = observedAt.plus(Duration.ofSeconds(30)),
            sections = listOf(
                SnapshotSection(
                    title = "신상품",
                    startAt = Instant.parse("2026-12-01T00:00:00Z"),
                    endAt = Instant.parse("2026-12-08T00:00:00Z"),
                    items = (1..itemCount).map { index ->
                        SnapshotItem(
                            productId = index.toLong(),
                            name = "가".repeat(ITEM_NAME_LENGTH),
                            price = index * 1_000L,
                            soldOut = index % 2 == 0,
                        )
                    },
                ),
            ),
        )
    }

    companion object {
        @JvmStatic
        @DynamicPropertySource
        fun registerProperties(registry: DynamicPropertyRegistry) {
            registry.add("spring.data.redis.host") { Containers.valkey.host }
            registry.add("spring.data.redis.port") { Containers.valkey.getMappedPort(Containers.VALKEY_PORT) }
        }

        private val OBSERVED_AT: Instant = Instant.parse("2026-12-01T00:00:12Z")
        private const val ITEM_NAME_LENGTH = 100
        private const val HUGE_ITEM_COUNT = 400
    }
}
