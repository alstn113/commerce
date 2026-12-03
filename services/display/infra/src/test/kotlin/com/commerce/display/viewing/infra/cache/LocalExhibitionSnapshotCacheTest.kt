package com.commerce.display.viewing.infra.cache

import com.commerce.display.viewing.application.ExhibitionSnapshotFixture
import com.commerce.display.viewing.infra.cache.config.SnapshotCacheProperties
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import java.time.Instant

class LocalExhibitionSnapshotCacheTest :
    DescribeSpec({
        val observedAt: Instant = Instant.parse("2026-12-01T00:00:00Z")

        describe("로컬 카드 캐시") {
            it("버전이 낮은 값은 높은 값을 덮지 못한다") {
                val cache = LocalExhibitionSnapshotCache(SnapshotCacheProperties())
                cache.put(ExhibitionSnapshotFixture.snapshotOf(version = 8, observedAt = observedAt))

                cache.put(ExhibitionSnapshotFixture.snapshotOf(version = 7, observedAt = observedAt.plusSeconds(60)))

                cache.find(1)?.version shouldBe 8
            }

            it("같은 버전은 더 늦게 관측한 값이 이기고 높은 버전은 항상 이긴다") {
                val cache = LocalExhibitionSnapshotCache(SnapshotCacheProperties())
                cache.put(ExhibitionSnapshotFixture.snapshotOf(version = 7, observedAt = observedAt))

                cache.put(ExhibitionSnapshotFixture.snapshotOf(version = 7, observedAt = observedAt.minusSeconds(5)))
                cache.find(1)?.observedAt shouldBe observedAt

                cache.put(ExhibitionSnapshotFixture.snapshotOf(version = 7, observedAt = observedAt.plusSeconds(5)))
                cache.find(1)?.observedAt shouldBe observedAt.plusSeconds(5)

                cache.put(ExhibitionSnapshotFixture.snapshotOf(version = 9, observedAt = observedAt.minusSeconds(100)))
                cache.find(1)?.version shouldBe 9
            }

            it("비우면 찾지 못한다") {
                val cache = LocalExhibitionSnapshotCache(SnapshotCacheProperties())
                cache.put(ExhibitionSnapshotFixture.snapshotOf(version = 1, observedAt = observedAt))

                cache.clear()

                cache.find(1) shouldBe null
            }
        }
    })
