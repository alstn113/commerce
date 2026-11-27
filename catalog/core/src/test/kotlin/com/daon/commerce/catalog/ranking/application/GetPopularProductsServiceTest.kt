package com.daon.commerce.catalog.ranking.application

import com.daon.commerce.catalog.ranking.application.dto.PopularProductsQuery
import com.daon.commerce.catalog.ranking.application.exception.PopularUnavailableException
import com.daon.commerce.catalog.ranking.application.port.PopularSnapshotPort
import com.daon.commerce.catalog.ranking.domain.PopularProduct
import com.daon.commerce.catalog.ranking.domain.PopularSnapshot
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

class GetPopularProductsServiceTest :
    DescribeSpec({
        val builtAt = Instant.parse("2026-11-26T03:00:00Z")
        val products = (1L..30L).map { id -> PopularProduct(productId = id, name = "p$id", price = id * 1_000) }
        val snapshot = PopularSnapshot(builtAt = builtAt, softUntil = builtAt.plusSeconds(10), items = products)
        val policy = RankingPolicyFixture.standard()

        fun serviceAt(
            secondsAfterBuilt: Long,
            current: PopularSnapshot?,
            refreshHandler: PopularSnapshotRefreshHandler,
        ): GetPopularProductsService {
            val popularSnapshotPort = mockk<PopularSnapshotPort>()
            every { popularSnapshotPort.current() } returns current
            return GetPopularProductsService(
                popularSnapshotPort = popularSnapshotPort,
                popularSnapshotRefreshHandler = refreshHandler,
                rankingPolicy = policy,
                clock = Clock.fixed(builtAt.plusSeconds(secondsAfterBuilt), ZoneOffset.UTC),
            )
        }

        describe("인기 상품 조회") {
            it("신선한 스냅샷은 갱신을 요청하지 않고 limit만큼 자른 순서 그대로 돌려준다") {
                val refreshHandler = mockk<PopularSnapshotRefreshHandler>(relaxed = true)

                val result = serviceAt(5, snapshot, refreshHandler)(PopularProductsQuery(limit = 20))

                result.items shouldBe products.take(20)
                result.stale shouldBe false
                result.windowHours shouldBe 24
                result.servableFor shouldBe Duration.ofSeconds(55)
                verify(exactly = 0) { refreshHandler.requestRefresh() }
            }

            it("논리 만료 뒤에도 서빙 상한 안이면 낡은 값을 주면서 갱신을 요청한다") {
                val refreshHandler = mockk<PopularSnapshotRefreshHandler>(relaxed = true)

                val result = serviceAt(30, snapshot, refreshHandler)(PopularProductsQuery(limit = 5))

                result.items.size shouldBe 5
                result.stale shouldBe true
                verify(exactly = 1) { refreshHandler.requestRefresh() }
            }

            it("서빙 상한을 넘은 스냅샷은 주지 않고 갱신을 요청한 채 거절한다") {
                val refreshHandler = mockk<PopularSnapshotRefreshHandler>(relaxed = true)

                shouldThrow<PopularUnavailableException> {
                    serviceAt(60, snapshot, refreshHandler)(PopularProductsQuery(limit = 20))
                }
                verify(exactly = 1) { refreshHandler.requestRefresh() }
            }

            it("스냅샷이 없으면 기다리거나 다른 곳을 읽지 않고 갱신을 요청한 채 거절한다") {
                val refreshHandler = mockk<PopularSnapshotRefreshHandler>(relaxed = true)

                shouldThrow<PopularUnavailableException> {
                    serviceAt(0, null, refreshHandler)(PopularProductsQuery(limit = 20))
                }
                verify(exactly = 1) { refreshHandler.requestRefresh() }
            }
        }
    })
