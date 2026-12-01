package com.commerce.catalog.ranking.application

import com.commerce.catalog.ranking.application.dto.ApplyOrderEventCommand
import com.commerce.catalog.ranking.application.exception.InvalidOrderSaleException
import com.commerce.catalog.ranking.domain.ApplyOutcome
import com.commerce.catalog.ranking.domain.SaleDirection
import com.commerce.catalog.ranking.domain.SoldItem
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

class ApplyOrderEventServiceTest :
    DescribeSpec({
        val now = Instant.parse("2026-11-26T03:30:00Z")
        val window = RankingPolicyFixture.standard().window
        val soldItems = listOf(SoldItem(productId = 101, quantity = 2))

        fun commandOf(paidAt: Instant?, items: List<SoldItem>? = soldItems): ApplyOrderEventCommand {
            return ApplyOrderEventCommand(
                eventId = "event-1",
                direction = SaleDirection.SOLD,
                paidAt = paidAt,
                items = items,
            )
        }

        describe("주문 사건 반영") {
            it("결제 시각이 없거나 품목이 없으면 저장소를 부르지 않고 건너뛴다") {
                val rankingBucketRepository = mockk<RankingBucketRepository>()
                val applyOrderEventService = ApplyOrderEventService(
                    rankingBucketRepository = rankingBucketRepository,
                    rankingPolicy = RankingPolicyFixture.standard(),
                    clock = Clock.fixed(now, ZoneOffset.UTC),
                )

                applyOrderEventService(commandOf(paidAt = null)) shouldBe ApplyOutcome.SKIPPED
                applyOrderEventService(commandOf(paidAt = now, items = null)) shouldBe ApplyOutcome.SKIPPED
                applyOrderEventService(commandOf(paidAt = now, items = emptyList())) shouldBe ApplyOutcome.SKIPPED
                verify(exactly = 0) { rankingBucketRepository.recordSale(any(), any(), any(), any(), any()) }
            }

            it("결제 시각이 속한 버킷에 반영하고 저장소의 결과를 그대로 돌려준다") {
                val rankingBucketRepository = mockk<RankingBucketRepository>()
                val paidAt = Instant.parse("2026-11-26T01:10:00Z")
                every {
                    rankingBucketRepository.recordSale(
                        "event-1",
                        window.bucketOf(paidAt),
                        now,
                        SaleDirection.SOLD,
                        soldItems,
                    )
                } returns ApplyOutcome.DUPLICATE
                val applyOrderEventService = ApplyOrderEventService(
                    rankingBucketRepository = rankingBucketRepository,
                    rankingPolicy = RankingPolicyFixture.standard(),
                    clock = Clock.fixed(now, ZoneOffset.UTC),
                )

                applyOrderEventService(commandOf(paidAt = paidAt)) shouldBe ApplyOutcome.DUPLICATE
            }

            it("시계가 앞선 결제 시각이 허용 범위 안이면 현재 버킷에 반영한다") {
                val rankingBucketRepository = mockk<RankingBucketRepository>()
                every { rankingBucketRepository.recordSale(any(), any(), any(), any(), any()) } returns
                    ApplyOutcome.APPLIED
                val applyOrderEventService = ApplyOrderEventService(
                    rankingBucketRepository = rankingBucketRepository,
                    rankingPolicy = RankingPolicyFixture.standard(),
                    clock = Clock.fixed(now, ZoneOffset.UTC),
                )

                applyOrderEventService(commandOf(paidAt = now.plus(Duration.ofMinutes(5)))) shouldBe
                    ApplyOutcome.APPLIED

                verify {
                    rankingBucketRepository.recordSale(
                        "event-1",
                        window.bucketOf(now),
                        now,
                        SaleDirection.SOLD,
                        soldItems,
                    )
                }
            }

            it("결제 시각이 허용 범위를 넘어 미래이면 반영하지 않고 잘못된 사건으로 거절한다") {
                val rankingBucketRepository = mockk<RankingBucketRepository>()
                val applyOrderEventService = ApplyOrderEventService(
                    rankingBucketRepository = rankingBucketRepository,
                    rankingPolicy = RankingPolicyFixture.standard(),
                    clock = Clock.fixed(now, ZoneOffset.UTC),
                )

                shouldThrow<InvalidOrderSaleException> {
                    applyOrderEventService(commandOf(paidAt = now.plus(Duration.ofMinutes(5)).plusMillis(1)))
                }
                verify(exactly = 0) { rankingBucketRepository.recordSale(any(), any(), any(), any(), any()) }
            }
        }
    })
