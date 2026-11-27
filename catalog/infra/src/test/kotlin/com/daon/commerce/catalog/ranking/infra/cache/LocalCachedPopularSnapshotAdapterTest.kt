package com.daon.commerce.catalog.ranking.infra.cache

import com.daon.commerce.catalog.ranking.application.port.PopularSnapshotRepository
import com.daon.commerce.catalog.ranking.domain.PopularSnapshot
import com.daon.commerce.catalog.ranking.infra.cache.config.PopularCacheProperties
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.springframework.dao.QueryTimeoutException
import java.time.Duration
import java.time.Instant

class LocalCachedPopularSnapshotAdapterTest :
    DescribeSpec({
        val snapshot = PopularSnapshot(
            builtAt = Instant.parse("2026-11-26T03:00:00Z"),
            softUntil = Instant.parse("2026-11-26T03:00:10Z"),
            items = emptyList(),
        )

        fun adapterOver(repository: PopularSnapshotRepository): LocalCachedPopularSnapshotAdapter {
            return LocalCachedPopularSnapshotAdapter(
                repository,
                PopularCacheProperties(localTtl = Duration.ofMinutes(1)),
            )
        }

        describe("로컬 캐시를 둔 인기 스냅샷 읽기") {
            it("로컬 캐시가 비워진 뒤 Redis 읽기가 실패하면 마지막으로 읽은 스냅샷을 돌려준다") {
                val repository = mockk<PopularSnapshotRepository>()
                every { repository.find() } returns snapshot andThenThrows QueryTimeoutException("timeout")
                val adapter = adapterOver(repository)

                adapter.current() shouldBe snapshot
                adapter.clear()

                adapter.current() shouldBe snapshot
            }

            it("읽은 적이 없는데 Redis 읽기가 실패하면 스냅샷이 없다") {
                val repository = mockk<PopularSnapshotRepository>()
                every { repository.find() } throws QueryTimeoutException("timeout")

                adapterOver(repository).current() shouldBe null
            }

            it("Redis가 스냅샷이 없다고 답하면 이전에 읽은 스냅샷을 더 이상 쓰지 않는다") {
                val repository = mockk<PopularSnapshotRepository>()
                every { repository.find() } returnsMany listOf(snapshot, null) andThenThrows
                    QueryTimeoutException("timeout")
                val adapter = adapterOver(repository)

                adapter.current() shouldBe snapshot
                adapter.clear()
                adapter.current() shouldBe null
                adapter.clear()

                adapter.current() shouldBe null
            }
        }
    })
