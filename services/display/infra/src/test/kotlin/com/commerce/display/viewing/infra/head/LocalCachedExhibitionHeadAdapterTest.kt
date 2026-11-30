package com.commerce.display.viewing.infra.head

import com.commerce.display.common.application.MonotonicClock
import com.commerce.display.exhibition.domain.DisplayStatus
import com.commerce.display.viewing.application.ViewingStatistics
import com.commerce.display.viewing.application.exception.ExhibitionUnavailableException
import com.commerce.display.viewing.domain.ExhibitionHead
import com.commerce.display.viewing.infra.head.config.ExhibitionHeadProperties
import com.commerce.display.viewing.infra.persistence.repository.ExhibitionHeadQueryRepository
import com.commerce.display.viewing.infra.persistence.repository.HeadReadResult
import io.github.resilience4j.bulkhead.BulkheadRegistry
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

class LocalCachedExhibitionHeadAdapterTest :
    DescribeSpec({
        val now: Instant = Instant.parse("2026-12-01T00:00:00Z")

        fun resultOf(contentVersion: Long): HeadReadResult {
            return HeadReadResult(
                head = ExhibitionHead(
                    status = DisplayStatus.PUBLISHED,
                    startAt = now.minusSeconds(60),
                    endAt = now.plusSeconds(3_600),
                    contentVersion = contentVersion,
                    minServeVersion = 1,
                ),
                databaseNow = now,
            )
        }

        fun adapterOf(
            repository: ExhibitionHeadQueryRepository,
            nanos: AtomicLong,
            properties: ExhibitionHeadProperties,
        ): LocalCachedExhibitionHeadAdapter {
            val monotonicClock = object : MonotonicClock {
                override fun nanoTime(): Long {
                    return nanos.get()
                }
            }
            return LocalCachedExhibitionHeadAdapter(
                exhibitionHeadQueryRepository = repository,
                monotonicClock = monotonicClock,
                clock = Clock.fixed(now, ZoneOffset.UTC),
                viewingStatistics = ViewingStatistics(monotonicClock),
                exhibitionHeadProperties = properties,
                headReadMeterBinder = HeadReadMeterBinder(),
                bulkheadRegistry = BulkheadRegistry.ofDefaults(),
            )
        }

        describe("읽기 칸") {
            it("없는 지면의 갱신은 아는 지면용 칸이 가득 차도 처음 보는 id용 칸으로 돈다") {
                val repository = mockk<ExhibitionHeadQueryRepository>()
                val nanos = AtomicLong(START_NANOS)
                val properties = ExhibitionHeadProperties(knownReadConcurrency = 1, unknownReadConcurrency = 1)
                val adapter = adapterOf(repository, nanos, properties)
                try {
                    every { repository.findHead(1) } returns resultOf(7)
                    every { repository.findHead(2) } returns HeadReadResult(head = null, databaseNow = now)
                    adapter.read(1)
                    adapter.read(2)
                    nanos.addAndGet(Duration.ofSeconds(2).toNanos())
                    val gate = CountDownLatch(1)
                    val entered = CountDownLatch(1)
                    every { repository.findHead(1) } answers {
                        entered.countDown()
                        gate.await(5, TimeUnit.SECONDS)
                        resultOf(7)
                    }

                    adapter.read(1)
                    entered.await(5, TimeUnit.SECONDS)
                    adapter.read(2)

                    verify(timeout = 2_000, exactly = 2) { repository.findHead(2) }
                    gate.countDown()
                } finally {
                    adapter.destroy()
                }
            }
        }

        describe("호출자가 기다림을 포기한 읽기") {
            it("기한 300ms를 넘겨 호출자가 이전 머리로 돌아가도 읽기 칸은 읽기가 끝날 때까지 남는다") {
                val repository = mockk<ExhibitionHeadQueryRepository>()
                val nanos = AtomicLong(START_NANOS)
                val properties = ExhibitionHeadProperties(
                    readDeadline = Duration.ofMillis(50),
                    knownReadConcurrency = 1,
                )
                val adapter = adapterOf(repository, nanos, properties)
                try {
                    every { repository.findHead(1) } returns resultOf(7)
                    every { repository.findHead(3) } returns resultOf(7)
                    adapter.read(1)
                    adapter.read(3)
                    nanos.addAndGet(Duration.ofSeconds(3).toNanos())
                    val gate = CountDownLatch(1)
                    every { repository.findHead(1) } answers {
                        gate.await(5, TimeUnit.SECONDS)
                        resultOf(7)
                    }

                    adapter.read(1).head?.contentVersion shouldBe 7
                    adapter.read(3).head?.contentVersion shouldBe 7
                    verify(exactly = 1) { repository.findHead(3) }
                    gate.countDown()
                    verify(timeout = 2_000, exactly = 2) { repository.findHead(1) }

                    adapter.read(3).head?.contentVersion shouldBe 7
                    verify(timeout = 2_000, exactly = 2) { repository.findHead(3) }
                } finally {
                    adapter.destroy()
                }
            }
        }

        describe("캐시를 건너뛰는 읽기") {
            it("요청보다 먼저 시작한 읽기에 합류했다면 그 읽기가 끝난 뒤 한 번 더 읽어 새 머리를 준다") {
                val repository = mockk<ExhibitionHeadQueryRepository>()
                val nanos = AtomicLong(START_NANOS)
                val adapter =
                    adapterOf(repository, nanos, ExhibitionHeadProperties(readDeadline = Duration.ofSeconds(5)))
                try {
                    every { repository.findHead(1) } returns resultOf(7)
                    adapter.read(1)
                    nanos.addAndGet(Duration.ofSeconds(2).toNanos())
                    val gate = CountDownLatch(1)
                    val entered = CountDownLatch(1)
                    every { repository.findHead(1) } answers {
                        entered.countDown()
                        gate.await(5, TimeUnit.SECONDS)
                        resultOf(7)
                    } andThen resultOf(10)
                    adapter.read(1)
                    entered.await(5, TimeUnit.SECONDS)
                    nanos.addAndGet(Duration.ofMillis(1).toNanos())

                    val fresh = CompletableFuture.supplyAsync { adapter.readFresh(1) }
                    gate.countDown()

                    fresh.get(5, TimeUnit.SECONDS).head?.contentVersion shouldBe 10
                    verify(exactly = 3) { repository.findHead(1) }
                } finally {
                    adapter.destroy()
                }
            }

            it("다시 읽지 못하면 이전 머리로 되돌아가지 않고 불가이며 일반 읽기는 이전 머리를 계속 쓴다") {
                val repository = mockk<ExhibitionHeadQueryRepository>()
                val adapter = adapterOf(repository, AtomicLong(START_NANOS), ExhibitionHeadProperties())
                try {
                    every { repository.findHead(1) } returns resultOf(7)
                    adapter.read(1)
                    every { repository.findHead(1) } throws IllegalStateException("db is down")

                    shouldThrow<ExhibitionUnavailableException> { adapter.readFresh(1) }
                    adapter.read(1).head?.contentVersion shouldBe 7
                } finally {
                    adapter.destroy()
                }
            }
        }
    }) {
    companion object {
        private const val START_NANOS = 1_000_000_000_000L
    }
}
