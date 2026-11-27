package com.daon.commerce.catalog.ranking.application

import com.daon.commerce.catalog.ranking.application.dto.RebuildRankingCommand
import com.daon.commerce.catalog.ranking.application.dto.RebuildRankingResult
import com.daon.commerce.catalog.ranking.application.exception.OrderUnavailableException
import com.daon.commerce.catalog.ranking.application.port.ProductSalesPort
import com.daon.commerce.catalog.ranking.application.port.RankingLockPort
import com.daon.commerce.catalog.ranking.application.port.RankingRebuildRepository
import com.daon.commerce.catalog.ranking.domain.ProductSalesPage
import com.daon.commerce.catalog.ranking.domain.PublishOutcome
import com.daon.commerce.catalog.ranking.domain.RankingLockName
import com.daon.commerce.catalog.ranking.domain.SoldItem
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.springframework.dao.QueryTimeoutException
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class RebuildRankingServiceTest :
    DescribeSpec({
        val now = Instant.parse("2026-11-26T03:30:00Z")

        class Fixture {
            val rankingLockPort = mockk<RankingLockPort>(relaxed = true)
            val rankingRebuildRepository = mockk<RankingRebuildRepository>(relaxed = true)
            val productSalesPort = mockk<ProductSalesPort>()
            val service = RebuildRankingService(
                rankingLockPort = rankingLockPort,
                rankingRebuildRepository = rankingRebuildRepository,
                productSalesPort = productSalesPort,
                rankingPolicy = RankingPolicyFixture.standard(rebuildAttempts = 2),
                clock = Clock.fixed(now, ZoneOffset.UTC),
            )

            init {
                every { rankingLockPort.acquire(RankingLockName.REBUILD, any()) } returns "token"
                every { rankingRebuildRepository.begin(any(), "token") } returns true
                every { rankingRebuildRepository.publish(any(), "token", any(), any()) } returns
                    PublishOutcome.PUBLISHED
                every { productSalesPort.fetchPage(any(), any(), any(), any()) } returns
                    ProductSalesPage(items = listOf(SoldItem(productId = 1, quantity = 2)), nextCursor = null)
            }
        }

        describe("랭킹 재구축") {
            it("버킷 24개를 최신부터 채우고 교체한 뒤 락을 푼다") {
                val fixture = Fixture()
                val filledBuckets = mutableListOf<Long>()
                every { fixture.rankingRebuildRepository.addPage(any(), capture(filledBuckets), any()) } returns true

                fixture.service(RebuildRankingCommand()) shouldBe RebuildRankingResult.REBUILT

                filledBuckets.size shouldBe 24
                filledBuckets shouldBe filledBuckets.sortedDescending()
                verify { fixture.rankingLockPort.release(RankingLockName.REBUILD, "token") }
            }

            it("현재 버킷은 재구축을 시작한 시각까지만 읽는다") {
                val fixture = Fixture()
                val windowEnds = mutableListOf<Instant>()
                every { fixture.productSalesPort.fetchPage(any(), capture(windowEnds), any(), any()) } returns
                    ProductSalesPage(items = emptyList(), nextCursor = null)

                fixture.service(RebuildRankingCommand())

                windowEnds.maxOrNull() shouldBe Instant.parse("2026-11-26T03:30:00Z")
                windowEnds.size shouldBe 24
            }

            it("쪽 하나라도 적용 여부가 불명확하면 그 실행을 버리고 새 실행 ID로 처음부터 다시 한다") {
                val fixture = Fixture()
                val runIds = mutableListOf<String>()
                var calls = 0
                every { fixture.rankingRebuildRepository.addPage(capture(runIds), any(), any()) } answers {
                    calls += 1
                    if (calls == 1) throw QueryTimeoutException("timeout")
                    true
                }

                fixture.service(RebuildRankingCommand()) shouldBe RebuildRankingResult.REBUILT

                (runIds.distinct().size >= 2) shouldBe true
                verify(exactly = 1) { fixture.rankingRebuildRepository.discard(runIds.first(), any()) }
            }

            it("재시도를 모두 쓰고도 불명확하면 실패로 끝낸다") {
                val fixture = Fixture()
                every { fixture.rankingRebuildRepository.addPage(any(), any(), any()) } throws
                    QueryTimeoutException("timeout")

                fixture.service(RebuildRankingCommand()) shouldBe RebuildRankingResult.FAILED

                verify(exactly = 2) { fixture.rankingRebuildRepository.begin(any(), "token") }
            }

            it("order를 읽지 못하면 임시 키를 버리고 실패로 끝내며 다시 시작하지 않는다") {
                val fixture = Fixture()
                every { fixture.productSalesPort.fetchPage(any(), any(), any(), any()) } throws
                    OrderUnavailableException("down")

                fixture.service(RebuildRankingCommand()) shouldBe RebuildRankingResult.FAILED

                verify(exactly = 1) { fixture.rankingRebuildRepository.begin(any(), "token") }
                verify(exactly = 1) { fixture.rankingRebuildRepository.discard(any(), any()) }
            }

            it("교체가 거절되면 임시 키를 버리고 실패로 끝낸다") {
                val fixture = Fixture()
                every { fixture.rankingRebuildRepository.addPage(any(), any(), any()) } returns true
                every { fixture.rankingRebuildRepository.publish(any(), "token", any(), any()) } returns
                    PublishOutcome.REJECTED

                fixture.service(RebuildRankingCommand()) shouldBe RebuildRankingResult.FAILED

                verify(exactly = 1) { fixture.rankingRebuildRepository.discard(any(), any()) }
            }

            it("락을 잡지 못하면 아무것도 하지 않는다") {
                val fixture = Fixture()
                every { fixture.rankingLockPort.acquire(RankingLockName.REBUILD, any()) } returns null

                fixture.service(RebuildRankingCommand()) shouldBe RebuildRankingResult.LOCK_NOT_ACQUIRED

                verify(exactly = 0) { fixture.rankingRebuildRepository.begin(any(), any()) }
            }

            it("주기가 아직 안 됐으면 다시 만들지 않지만 준비된 적이 없으면 바로 만든다") {
                val fixture = Fixture()
                every { fixture.rankingRebuildRepository.addPage(any(), any(), any()) } returns true
                every { fixture.rankingRebuildRepository.readyAt() } returns now.minusSeconds(60)

                fixture.service(RebuildRankingCommand(requireDue = true)) shouldBe RebuildRankingResult.NOT_DUE

                every { fixture.rankingRebuildRepository.readyAt() } returns null

                fixture.service(RebuildRankingCommand(requireDue = true)) shouldBe RebuildRankingResult.REBUILT
            }
        }
    })
