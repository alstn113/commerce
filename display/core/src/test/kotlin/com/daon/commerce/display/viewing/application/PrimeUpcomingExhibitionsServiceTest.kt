package com.daon.commerce.display.viewing.application

import com.daon.commerce.display.exhibition.domain.DisplayStatus
import com.daon.commerce.display.exhibition.domain.ExhibitionOutline
import com.daon.commerce.display.exhibition.domain.exhibitionOf
import com.daon.commerce.display.exhibition.domain.sectionOf
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import org.springframework.dao.QueryTimeoutException
import java.time.Duration
import java.time.Instant

class PrimeUpcomingExhibitionsServiceTest :
    DescribeSpec({
        fun upcomingAt(now: Instant, minServeVersion: Long = 1): ExhibitionOutline {
            return ExhibitionOutline(
                id = 1,
                title = "곧 시작",
                status = DisplayStatus.PUBLISHED,
                startAt = now.plusSeconds(30),
                endAt = now.plusSeconds(3_600),
                version = 7,
                minServeVersion = minServeVersion,
            )
        }

        fun serviceOf(harness: AssemblyHarness): PrimeUpcomingExhibitionsService {
            return PrimeUpcomingExhibitionsService(
                exhibitionRepository = harness.exhibitionRepository,
                exhibitionSnapshotStore = harness.snapshotStore,
                assembleExhibitionHandler = harness.handler,
                viewingPolicy = harness.policy,
                clock = harness.clock,
            )
        }

        describe("예약 워밍") {
            it("시작 60초 전 지면을 신선한 값이 없을 때만 미리 만든다") {
                val harness = AssemblyHarness()
                val now = harness.clock.instant()
                harness.productCardReader.onSale(1)
                every {
                    harness.exhibitionRepository.findPublishedStartingBetween(now, now.plus(Duration.ofSeconds(60)))
                } returns
                    listOf(upcomingAt(now))
                every { harness.exhibitionRepository.find(1) } returns
                    exhibitionOf(listOf(sectionOf(listOf(1))), version = 7)
                val service = serviceOf(harness)

                service() shouldBe 1
                harness.awaitUntil { harness.snapshotStore.local[1] != null }
                service() shouldBe 0
                harness.productCardReader.calls.size shouldBe 1
            }

            it("로컬 값이 floor보다 낮거나 soft 만료됐으면 다시 만든다") {
                val harness = AssemblyHarness()
                val now = harness.clock.instant()
                harness.productCardReader.onSale(1)
                every { harness.exhibitionRepository.findPublishedStartingBetween(any(), any()) } returns
                    listOf(upcomingAt(now, minServeVersion = 8))
                every { harness.exhibitionRepository.find(1) } returns
                    exhibitionOf(listOf(sectionOf(listOf(1))), version = 8)
                harness.snapshotStore.local[1] = ExhibitionSnapshotFixture.snapshotOf(version = 7, observedAt = now)

                serviceOf(harness)() shouldBe 1
            }

            it("저장소를 못 읽으면 아무것도 하지 않는다") {
                val harness = AssemblyHarness()
                every { harness.exhibitionRepository.findPublishedStartingBetween(any(), any()) } throws
                    QueryTimeoutException("down")

                serviceOf(harness)() shouldBe 0
            }
        }
    })
