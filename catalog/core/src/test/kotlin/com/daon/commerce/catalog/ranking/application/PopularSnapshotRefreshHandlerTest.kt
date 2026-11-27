package com.daon.commerce.catalog.ranking.application

import com.daon.commerce.catalog.common.domain.ProductStatus
import com.daon.commerce.catalog.ranking.application.dto.RefreshPopularSnapshotResult
import com.daon.commerce.catalog.ranking.application.exception.OrderUnavailableException
import com.daon.commerce.catalog.ranking.application.port.PopularSnapshotRepository
import com.daon.commerce.catalog.ranking.application.port.ProductStatusPort
import com.daon.commerce.catalog.ranking.application.port.RankingBucketRepository
import com.daon.commerce.catalog.ranking.application.port.RankingLockPort
import com.daon.commerce.catalog.ranking.application.port.RankingRebuildRepository
import com.daon.commerce.catalog.ranking.domain.PopularSnapshot
import com.daon.commerce.catalog.ranking.domain.ProductStatusSnapshot
import com.daon.commerce.catalog.ranking.domain.RankedProduct
import com.daon.commerce.catalog.ranking.domain.RankingLockName
import com.daon.commerce.catalog.ranking.domain.SnapshotSaveOutcome
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class PopularSnapshotRefreshHandlerTest :
    DescribeSpec({
        val now = Instant.parse("2026-11-26T03:30:00Z")

        class Fixture(snapshotSize: Int = 100) {
            val rankingLockPort = mockk<RankingLockPort>(relaxed = true)
            val rankingBucketRepository = mockk<RankingBucketRepository>()
            val rankingRebuildRepository = mockk<RankingRebuildRepository>()
            val popularSnapshotRepository = mockk<PopularSnapshotRepository>()
            val productStatusPort = mockk<ProductStatusPort>()
            val saved = slot<PopularSnapshot>()
            val handler = PopularSnapshotRefreshHandler(
                rankingLockPort = rankingLockPort,
                rankingBucketRepository = rankingBucketRepository,
                rankingRebuildRepository = rankingRebuildRepository,
                popularSnapshotRepository = popularSnapshotRepository,
                productStatusPort = productStatusPort,
                rankingPolicy = RankingPolicyFixture.standard(snapshotSize = snapshotSize),
                clock = Clock.fixed(now, ZoneOffset.UTC),
            )

            init {
                every { rankingLockPort.acquire(RankingLockName.REFRESH, any()) } returns "token"
                every { rankingRebuildRepository.readyAt() } returns now.minusSeconds(60)
                every { popularSnapshotRepository.find() } returns null
                every { popularSnapshotRepository.save(capture(saved), "token") } returns SnapshotSaveOutcome.SAVED
            }

            fun candidates(vararg candidates: RankedProduct) {
                every { rankingBucketRepository.topCandidates(any(), any()) } returns candidates.toList()
            }

            fun statuses(vararg statuses: ProductStatusSnapshot) {
                every { productStatusPort.lookup(any()) } returns statuses.toList()
            }
        }

        fun status(
            productId: Long,
            status: ProductStatus = ProductStatus.ON_SALE,
        ): ProductStatusSnapshot {
            return ProductStatusSnapshot(productId = productId, status = status, name = "p$productId", price = 1_000)
        }

        describe("인기 스냅샷 갱신") {
            it("판매 중이 아닌 상품과 order에 없는 상품은 빼고 점수 순서로 스냅샷에 싣는다") {
                val fixture = Fixture()
                fixture.candidates(
                    RankedProduct(productId = 1, score = 50),
                    RankedProduct(productId = 2, score = 40),
                    RankedProduct(productId = 3, score = 30),
                    RankedProduct(productId = 4, score = 20),
                )
                fixture.statuses(
                    status(4),
                    status(1),
                    status(2, ProductStatus.SUSPENDED),
                    status(3, ProductStatus.DELETED),
                )

                fixture.handler.refresh(requireStale = false) shouldBe RefreshPopularSnapshotResult.REFRESHED

                fixture.saved.captured.items.map { item -> item.productId } shouldBe listOf(1L, 4L)
                fixture.saved.captured.builtAt shouldBe now
                fixture.saved.captured.softUntil shouldBe now.plusSeconds(10)
            }

            it("동률은 상품 ID 오름차순으로 정하고 스냅샷 크기에서 자른다") {
                val fixture = Fixture(snapshotSize = 2)
                fixture.candidates(
                    RankedProduct(productId = 30, score = 10),
                    RankedProduct(productId = 9, score = 10),
                    RankedProduct(productId = 100, score = 10),
                    RankedProduct(productId = 5, score = 20),
                )
                fixture.statuses(status(30), status(9), status(100), status(5))

                fixture.handler.refresh(requireStale = false)

                fixture.saved.captured.items.map { item -> item.productId } shouldBe listOf(5L, 9L)
            }

            it("락을 잡지 못하면 아무것도 읽거나 쓰지 않는다") {
                val fixture = Fixture()
                every { fixture.rankingLockPort.acquire(RankingLockName.REFRESH, any()) } returns null

                fixture.handler.refresh(requireStale = false) shouldBe RefreshPopularSnapshotResult.LOCK_NOT_ACQUIRED

                verify(exactly = 0) { fixture.rankingBucketRepository.topCandidates(any(), any()) }
                verify(exactly = 0) { fixture.popularSnapshotRepository.save(any(), any()) }
            }

            it("신선도를 요구하면 락을 잡은 뒤 다시 읽어 이미 신선하면 만들지 않는다") {
                val fixture = Fixture()
                every { fixture.popularSnapshotRepository.find() } returns
                    PopularSnapshot(builtAt = now, softUntil = now.plusSeconds(10), items = emptyList())

                fixture.handler.refresh(requireStale = true) shouldBe RefreshPopularSnapshotResult.STILL_FRESH

                verify(exactly = 0) { fixture.rankingBucketRepository.topCandidates(any(), any()) }
                verify { fixture.rankingLockPort.release(RankingLockName.REFRESH, "token") }
            }

            it("첫 재구축이 끝나기 전에는 스냅샷을 만들지 않는다") {
                val fixture = Fixture()
                every { fixture.rankingRebuildRepository.readyAt() } returns null

                fixture.handler.refresh(requireStale = false) shouldBe RefreshPopularSnapshotResult.NOT_READY

                verify(exactly = 0) { fixture.popularSnapshotRepository.save(any(), any()) }
            }

            it("order 재확인이 실패하면 옛 스냅샷을 그대로 두고 락을 푼다") {
                val fixture = Fixture()
                fixture.candidates(RankedProduct(productId = 1, score = 50))
                every { fixture.productStatusPort.lookup(any()) } throws OrderUnavailableException("down")

                fixture.handler.refresh(requireStale = false) shouldBe RefreshPopularSnapshotResult.ORDER_UNAVAILABLE

                verify(exactly = 0) { fixture.popularSnapshotRepository.save(any(), any()) }
                verify { fixture.rankingLockPort.release(RankingLockName.REFRESH, "token") }
            }

            it("저장 직전에 락을 잃었으면 결과를 그대로 알린다") {
                val fixture = Fixture()
                fixture.candidates(RankedProduct(productId = 1, score = 50))
                fixture.statuses(status(1))
                every { fixture.popularSnapshotRepository.save(any(), "token") } returns SnapshotSaveOutcome.LOCK_LOST

                fixture.handler.refresh(requireStale = false) shouldBe RefreshPopularSnapshotResult.LOCK_LOST
            }
        }
    })
