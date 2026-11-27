package com.daon.commerce.catalog.ranking.infra.metrics

import com.daon.commerce.catalog.ranking.application.port.PopularSnapshotRepository
import com.daon.commerce.catalog.ranking.domain.PopularSnapshot
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import io.mockk.every
import io.mockk.mockk
import java.time.Clock
import java.time.Instant

class PopularSnapshotAgeMeterBinderTest :
    DescribeSpec({
        val startedAt = Instant.parse("2026-11-26T03:00:00Z")

        describe("인기 스냅샷 나이 게이지") {
            it("스냅샷이 만들어진 시각부터 나이를 잰다") {
                var now = startedAt
                val clock = mockk<Clock>()
                every { clock.instant() } answers { now }
                val popularSnapshotRepository = mockk<PopularSnapshotRepository>()
                val binder = PopularSnapshotAgeMeterBinder(popularSnapshotRepository, clock)
                val registry = SimpleMeterRegistry()
                binder.bindTo(registry)
                val gauge = registry.get("commerce.backlog.age").tag("pipeline", "popular-snapshot").gauge()

                now = startedAt.plusSeconds(20)
                gauge.value() shouldBe 20.0

                every { popularSnapshotRepository.find() } returns
                    PopularSnapshot(
                        builtAt = now.minusSeconds(3),
                        softUntil = now.plusSeconds(7),
                        items = emptyList(),
                    )
                binder.refresh()
                gauge.value() shouldBe 3.0
            }

            it("저장소 조회가 실패하면 경고만 남기고 나이를 계속 늘린다") {
                var now = startedAt
                val clock = mockk<Clock>()
                every { clock.instant() } answers { now }
                val popularSnapshotRepository = mockk<PopularSnapshotRepository>()
                every { popularSnapshotRepository.find() } throws IllegalStateException("redis is down")
                val binder = PopularSnapshotAgeMeterBinder(popularSnapshotRepository, clock)
                val registry = SimpleMeterRegistry()
                binder.bindTo(registry)
                val gauge = registry.get("commerce.backlog.age").tag("pipeline", "popular-snapshot").gauge()

                now = startedAt.plusSeconds(45)
                binder.refresh()

                gauge.value() shouldBe 45.0
            }
        }
    })
