package com.commerce.catalog.ranking.application

import com.commerce.catalog.ranking.application.dto.PopularProductsQuery
import com.commerce.catalog.ranking.application.exception.PopularUnavailableException
import com.commerce.catalog.ranking.domain.PopularProduct
import com.commerce.catalog.ranking.domain.PopularSnapshot
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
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

        fun serviceAt(secondsAfterBuilt: Long, current: PopularSnapshot?): GetPopularProductsService {
            val popularSnapshotReader = mockk<PopularSnapshotReader>()
            every { popularSnapshotReader.current() } returns current
            return GetPopularProductsService(
                popularSnapshotReader = popularSnapshotReader,
                rankingPolicy = policy,
                clock = Clock.fixed(builtAt.plusSeconds(secondsAfterBuilt), ZoneOffset.UTC),
            )
        }

        describe("인기 상품 조회") {
            it("신선한 스냅샷은 limit만큼 자른 순서 그대로 돌려준다") {
                val result = serviceAt(5, snapshot)(PopularProductsQuery(limit = 20))

                result.items shouldBe products.take(20)
                result.stale shouldBe false
                result.windowHours shouldBe 24
                result.servableFor shouldBe Duration.ofSeconds(55)
            }

            it("논리 만료 뒤에도 서빙 상한 안이면 낡았다고 표시한 채 낡은 값을 준다") {
                val result = serviceAt(30, snapshot)(PopularProductsQuery(limit = 5))

                result.items.size shouldBe 5
                result.stale shouldBe true
            }

            it("서빙 상한을 넘은 스냅샷은 주지 않고 거절한다") {
                shouldThrow<PopularUnavailableException> {
                    serviceAt(60, snapshot)(PopularProductsQuery(limit = 20))
                }
            }

            it("스냅샷이 없으면 기다리거나 다른 곳을 읽지 않고 거절한다") {
                shouldThrow<PopularUnavailableException> {
                    serviceAt(0, null)(PopularProductsQuery(limit = 20))
                }
            }
        }
    })
