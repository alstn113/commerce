package com.daon.commerce.display.exhibition.domain

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import java.time.Duration

class ExhibitionExposureTest :
    DescribeSpec({
        val before = exhibitionOf(listOf(sectionOf(listOf(1, 2)), sectionOf(listOf(3), title = "추천", sortOrder = 2)))

        describe("노출 축소 판정") {
            it("상품이나 구좌를 더하거나 순서·제목·창 확대만 바꾸면 축소가 아니다") {
                val added = exhibitionOf(
                    listOf(
                        sectionOf(listOf(2, 1, 9), title = "새 제목", sortOrder = 5),
                        sectionOf(listOf(3), title = "추천", sortOrder = 2),
                        sectionOf(listOf(7), title = "추가", sortOrder = 3),
                    ),
                    endAt = PAGE_END.plus(Duration.ofDays(3)),
                )

                added.narrowsExposureFrom(before) shouldBe false
            }

            it("구좌에서 상품을 빼면 축소다") {
                val removedProduct = exhibitionOf(
                    listOf(sectionOf(listOf(1)), sectionOf(listOf(3), title = "추천", sortOrder = 2)),
                )

                removedProduct.narrowsExposureFrom(before) shouldBe true
            }

            it("구좌를 통째로 빼면 축소다") {
                exhibitionOf(listOf(sectionOf(listOf(1, 2)))).narrowsExposureFrom(before) shouldBe true
            }

            it("구좌 상태가 공개를 벗어나면 축소다") {
                val suspended = exhibitionOf(
                    listOf(
                        sectionOf(listOf(1, 2), status = DisplayStatus.SUSPENDED),
                        sectionOf(listOf(3), title = "추천", sortOrder = 2),
                    ),
                )

                suspended.narrowsExposureFrom(before) shouldBe true
            }

            it("구좌 창이 줄거나 지면 창이 줄어 구좌가 잘리면 축소다") {
                val sectionShrunk = exhibitionOf(
                    listOf(
                        sectionOf(listOf(1, 2), endAt = PAGE_END.minus(Duration.ofDays(1))),
                        sectionOf(listOf(3), title = "추천", sortOrder = 2),
                    ),
                )
                val pageShrunk = exhibitionOf(before.sections, endAt = PAGE_END.minus(Duration.ofDays(1)))

                sectionShrunk.narrowsExposureFrom(before) shouldBe true
                pageShrunk.narrowsExposureFrom(before) shouldBe true
            }

            it("같은 상품을 다른 구좌로 옮기면 축소가 아니다") {
                val moved = exhibitionOf(listOf(sectionOf(listOf(1)), sectionOf(listOf(3, 2), title = "추천")))

                moved.narrowsExposureFrom(before) shouldBe false
            }

            it("이어 붙은 구좌 두 개가 같은 상품을 이어 받으면 축소가 아니다") {
                val middle = PAGE_START.plus(Duration.ofDays(7))
                val previous = exhibitionOf(listOf(sectionOf(listOf(1))))
                val split = exhibitionOf(
                    listOf(
                        sectionOf(listOf(1), endAt = middle),
                        sectionOf(listOf(1), startAt = middle, sortOrder = 2),
                    ),
                )

                split.narrowsExposureFrom(previous) shouldBe false
            }

            it("공개되지 않은 구좌만 바뀌면 축소가 아니다") {
                val draft = exhibitionOf(listOf(sectionOf(listOf(1, 2), status = DisplayStatus.DRAFT)))
                val emptied = exhibitionOf(listOf(sectionOf(listOf(1), status = DisplayStatus.DRAFT)))

                emptied.narrowsExposureFrom(draft) shouldBe false
            }
        }
    })
