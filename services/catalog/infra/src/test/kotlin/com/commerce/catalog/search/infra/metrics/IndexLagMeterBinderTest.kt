package com.commerce.catalog.search.infra.metrics

import com.commerce.catalog.search.application.IndexFreshnessReader
import com.commerce.support.LogCapture
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import io.mockk.every
import io.mockk.mockk
import java.time.Clock
import java.time.Instant

class IndexLagMeterBinderTest :
    DescribeSpec({
        val startedAt = Instant.parse("2026-11-26T03:00:00Z")

        describe("색인 지연 게이지") {
            it("읽기 전에는 기동 시각부터 나이가 늘고 읽은 뒤에는 마지막 색인 사건의 시각부터 잰다") {
                var now = startedAt
                val clock = mockk<Clock>()
                every { clock.instant() } answers { now }
                val indexFreshnessReader = mockk<IndexFreshnessReader>()
                val binder = IndexLagMeterBinder(indexFreshnessReader, clock)
                val registry = SimpleMeterRegistry()
                binder.bindTo(registry)
                val gauge = registry.get("commerce.backlog.age").tag("pipeline", "index-lag").gauge()

                now = startedAt.plusSeconds(100)
                gauge.value() shouldBe 100.0

                every { indexFreshnessReader.lastIndexedOccurredAt() } returns now.minusSeconds(40)
                binder.refresh()
                gauge.value() shouldBe 40.0

                now = now.plusSeconds(25)
                gauge.value() shouldBe 65.0
            }

            it("알 수 없으면 나이를 되돌리지 않고 계속 늘린다") {
                var now = startedAt
                val clock = mockk<Clock>()
                every { clock.instant() } answers { now }
                val indexFreshnessReader = mockk<IndexFreshnessReader>()
                every { indexFreshnessReader.lastIndexedOccurredAt() } returns startedAt
                val binder = IndexLagMeterBinder(indexFreshnessReader, clock)
                val registry = SimpleMeterRegistry()
                binder.bindTo(registry)
                val gauge = registry.get("commerce.backlog.age").tag("pipeline", "index-lag").gauge()
                binder.refresh()

                every { indexFreshnessReader.lastIndexedOccurredAt() } returns null
                now = startedAt.plusSeconds(90)
                binder.refresh()

                gauge.value() shouldBe 90.0
            }

            it("읽기가 실패하면 예외 메시지 없이 예외 클래스 이름만 WARN으로 남기고 나이는 계속 늘린다") {
                var now = startedAt
                val clock = mockk<Clock>()
                every { clock.instant() } answers { now }
                val indexFreshnessReader = mockk<IndexFreshnessReader>()
                every { indexFreshnessReader.lastIndexedOccurredAt() } throws
                    IllegalStateException("opensearch.internal:9200 answered a secret body")
                val binder = IndexLagMeterBinder(indexFreshnessReader, clock)
                val registry = SimpleMeterRegistry()
                binder.bindTo(registry)
                val gauge = registry.get("commerce.backlog.age").tag("pipeline", "index-lag").gauge()

                LogCapture(IndexLagMeterBinder::class.java).use { log ->
                    binder.refresh()

                    log.warnings shouldBe
                        listOf("backlog age refresh failed: pipeline=index-lag, cause=IllegalStateException")
                }
                now = startedAt.plusSeconds(30)
                gauge.value() shouldBe 30.0
            }

            it("시작하면 갱신 스레드가 돌고 멈추면 끝난다") {
                val clock = mockk<Clock>()
                every { clock.instant() } returns startedAt
                val indexFreshnessReader = mockk<IndexFreshnessReader>()
                every { indexFreshnessReader.lastIndexedOccurredAt() } returns null
                val binder = IndexLagMeterBinder(indexFreshnessReader, clock)

                binder.start()
                binder.isRunning shouldBe true
                binder.stop()

                binder.isRunning shouldBe false
            }
        }
    })
