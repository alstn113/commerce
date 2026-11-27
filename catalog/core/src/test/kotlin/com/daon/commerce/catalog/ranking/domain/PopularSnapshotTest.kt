package com.daon.commerce.catalog.ranking.domain

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import java.time.Duration
import java.time.Instant

class PopularSnapshotTest :
    DescribeSpec({
        val builtAt = Instant.parse("2026-11-26T03:00:00Z")
        val snapshot = PopularSnapshot(
            builtAt = builtAt,
            softUntil = builtAt.plusSeconds(10),
            items = emptyList(),
        )
        val hardTtl = Duration.ofSeconds(60)

        describe("인기 스냅샷의 만료") {
            it("논리 만료 시각 전에는 신선하고 그 시각부터는 낡았다") {
                snapshot.isFreshAt(builtAt.plusSeconds(9)) shouldBe true
                snapshot.isFreshAt(builtAt.plusSeconds(10)) shouldBe false
            }

            it("서빙 상한은 만든 시각에서 hardTtl 뒤이고 그 시각부터는 내주지 않는다") {
                snapshot.servableUntil(hardTtl) shouldBe builtAt.plusSeconds(60)
                snapshot.isServableAt(builtAt.plusSeconds(59), hardTtl) shouldBe true
                snapshot.isServableAt(builtAt.plusSeconds(60), hardTtl) shouldBe false
            }
        }
    })
