package com.daon.commerce.display.viewing.infra.cache

import com.daon.commerce.display.viewing.domain.ExhibitionSnapshot
import com.daon.commerce.display.viewing.infra.cache.config.SnapshotCacheProperties
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import java.time.Instant

class LocalExhibitionSnapshotCacheTest :
    DescribeSpec({
        val observedAt: Instant = Instant.parse("2026-12-01T00:00:00Z")

        fun snapshotOf(version: Long, observed: Instant = observedAt): ExhibitionSnapshot {
            return ExhibitionSnapshot(
                exhibitionId = 1,
                title = "제목",
                startAt = observedAt,
                endAt = observedAt.plusSeconds(3_600),
                version = version,
                observedAt = observed,
                softUntil = observed.plusSeconds(30),
                sections = emptyList(),
            )
        }

        describe("로컬 카드 캐시") {
            it("버전이 낮은 값은 높은 값을 덮지 못한다") {
                val cache = LocalExhibitionSnapshotCache(SnapshotCacheProperties())
                cache.put(snapshotOf(version = 8))

                cache.put(snapshotOf(version = 7, observed = observedAt.plusSeconds(60)))

                cache.find(1)?.version shouldBe 8
            }

            it("같은 버전은 더 늦게 관측한 값이 이기고 높은 버전은 항상 이긴다") {
                val cache = LocalExhibitionSnapshotCache(SnapshotCacheProperties())
                cache.put(snapshotOf(version = 7))

                cache.put(snapshotOf(version = 7, observed = observedAt.minusSeconds(5)))
                cache.find(1)?.observedAt shouldBe observedAt

                cache.put(snapshotOf(version = 7, observed = observedAt.plusSeconds(5)))
                cache.find(1)?.observedAt shouldBe observedAt.plusSeconds(5)

                cache.put(snapshotOf(version = 9, observed = observedAt.minusSeconds(100)))
                cache.find(1)?.version shouldBe 9
            }

            it("비우면 찾지 못한다") {
                val cache = LocalExhibitionSnapshotCache(SnapshotCacheProperties())
                cache.put(snapshotOf(version = 1))

                cache.clear()

                cache.find(1) shouldBe null
            }
        }
    })
