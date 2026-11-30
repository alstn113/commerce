package com.commerce.catalog.ranking.application

import com.commerce.catalog.common.domain.ProductStatus
import com.commerce.catalog.ranking.application.dto.RefreshPopularSnapshotResult
import com.commerce.catalog.ranking.application.exception.OrderUnavailableException
import com.commerce.catalog.ranking.domain.PopularSnapshot
import com.commerce.catalog.ranking.domain.ProductStatusSnapshot
import com.commerce.catalog.ranking.domain.RankedProduct
import com.commerce.catalog.ranking.domain.SnapshotSaveOutcome
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class RefreshPopularSnapshotServiceTest :
    DescribeSpec({
        val now = Instant.parse("2026-11-26T03:30:00Z")

        class Fixture(snapshotSize: Int = 100) {
            val rankingBucketRepository = mockk<RankingBucketRepository>()
            val rankingRebuildRepository = mockk<RankingRebuildRepository>()
            val popularSnapshotRepository = mockk<PopularSnapshotRepository>()
            val productStatusReader = mockk<ProductStatusReader>()
            val saved = slot<PopularSnapshot>()
            val refreshPopularSnapshotService = RefreshPopularSnapshotService(
                rankingBucketRepository = rankingBucketRepository,
                rankingRebuildRepository = rankingRebuildRepository,
                popularSnapshotRepository = popularSnapshotRepository,
                productStatusReader = productStatusReader,
                rankingPolicy = RankingPolicyFixture.standard(snapshotSize = snapshotSize),
                clock = Clock.fixed(now, ZoneOffset.UTC),
            )

            init {
                every { rankingRebuildRepository.readyAt() } returns now.minusSeconds(60)
                every { popularSnapshotRepository.save(capture(saved)) } returns SnapshotSaveOutcome.SAVED
            }

            fun candidates(vararg candidates: RankedProduct) {
                every { rankingBucketRepository.topCandidates(any(), any()) } returns candidates.toList()
            }

            fun statuses(vararg statuses: ProductStatusSnapshot) {
                every { productStatusReader.lookup(any()) } returns statuses.toList()
            }
        }

        fun status(productId: Long, status: ProductStatus = ProductStatus.ON_SALE): ProductStatusSnapshot {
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

                fixture.refreshPopularSnapshotService() shouldBe RefreshPopularSnapshotResult.REFRESHED

                fixture.saved.captured.items
                    .map { item -> item.productId } shouldBe listOf(1L, 4L)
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

                fixture.refreshPopularSnapshotService()

                fixture.saved.captured.items
                    .map { item -> item.productId } shouldBe listOf(5L, 9L)
            }

            it("첫 재구축이 끝나기 전에는 스냅샷을 만들지 않는다") {
                val fixture = Fixture()
                every { fixture.rankingRebuildRepository.readyAt() } returns null

                fixture.refreshPopularSnapshotService() shouldBe RefreshPopularSnapshotResult.NOT_READY

                verify(exactly = 0) { fixture.popularSnapshotRepository.save(any()) }
            }

            it("order 재확인이 실패하면 옛 스냅샷을 그대로 둔다") {
                val fixture = Fixture()
                fixture.candidates(RankedProduct(productId = 1, score = 50))
                every { fixture.productStatusReader.lookup(any()) } throws OrderUnavailableException("down")

                fixture.refreshPopularSnapshotService() shouldBe RefreshPopularSnapshotResult.ORDER_UNAVAILABLE

                verify(exactly = 0) { fixture.popularSnapshotRepository.save(any()) }
            }

            it("더 새로운 스냅샷이 이미 저장돼 있으면 결과를 그대로 알린다") {
                val fixture = Fixture()
                fixture.candidates(RankedProduct(productId = 1, score = 50))
                fixture.statuses(status(1))
                every { fixture.popularSnapshotRepository.save(any()) } returns SnapshotSaveOutcome.NEWER_EXISTS

                fixture.refreshPopularSnapshotService() shouldBe RefreshPopularSnapshotResult.NEWER_EXISTS
            }
        }
    })
