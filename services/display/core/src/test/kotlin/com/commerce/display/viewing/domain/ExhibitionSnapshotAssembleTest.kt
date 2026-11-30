package com.commerce.display.viewing.domain

import com.commerce.display.exhibition.domain.DisplayStatus
import com.commerce.display.exhibition.domain.ExhibitionSection
import com.commerce.display.exhibition.domain.PAGE_END
import com.commerce.display.exhibition.domain.PAGE_START
import com.commerce.display.exhibition.domain.exhibitionOf
import com.commerce.display.exhibition.domain.sectionOf
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import java.time.Duration
import java.time.Instant

class ExhibitionSnapshotAssembleTest :
    DescribeSpec({
        val observedAt: Instant = Instant.parse("2026-12-01T00:00:12Z")

        fun cardOf(productId: Long, onSale: Boolean = true, purchasable: Boolean = true): ProductCard {
            return ProductCard(
                productId = productId,
                name = "상품 $productId",
                price = productId * 1_000,
                onSale = onSale,
                purchasable = purchasable,
            )
        }

        fun assemble(sections: List<ExhibitionSection>, cards: List<ProductCard>): ExhibitionSnapshot {
            return ExhibitionSnapshot.assemble(
                exhibition = exhibitionOf(sections, version = 9),
                cards = cards,
                observedAt = observedAt,
                softUntil = observedAt.plus(Duration.ofSeconds(30)),
            )
        }

        describe("스냅샷 조립") {
            it("판매중이 아니거나 응답에 없는 상품은 숨기고 편성 순서를 지킨다") {
                val snapshot = assemble(
                    listOf(sectionOf(listOf(3, 1, 2, 4))),
                    listOf(cardOf(1), cardOf(2, onSale = false), cardOf(3)),
                )

                snapshot.sections
                    .single()
                    .items
                    .map { item -> item.productId } shouldBe listOf(3L, 1L)
                snapshot.version shouldBe 9
                snapshot.softUntil shouldBe observedAt.plus(Duration.ofSeconds(30))
            }

            it("품절 표시는 구매 가능의 반대다") {
                val snapshot = assemble(
                    listOf(sectionOf(listOf(1, 2))),
                    listOf(cardOf(1, purchasable = true), cardOf(2, purchasable = false)),
                )

                snapshot.sections
                    .single()
                    .items
                    .map { item -> item.soldOut } shouldBe listOf(false, true)
            }

            it("카드가 0장이 된 구좌와 공개되지 않은 구좌는 뺀다") {
                val snapshot = assemble(
                    listOf(
                        sectionOf(listOf(1), title = "공개"),
                        sectionOf(listOf(2), title = "전부 중지", sortOrder = 2),
                        sectionOf(listOf(1), title = "초안", status = DisplayStatus.DRAFT, sortOrder = 3),
                    ),
                    listOf(cardOf(1), cardOf(2, onSale = false)),
                )

                snapshot.sections.map { section -> section.title } shouldBe listOf("공개")
                snapshot.cardCount shouldBe 1
            }

            it("구좌 창은 스냅샷에 그대로 두고 서빙 때 now로 거른다") {
                val snapshot = assemble(
                    listOf(sectionOf(listOf(1), endAt = PAGE_START.plus(Duration.ofDays(1)))),
                    listOf(cardOf(1)),
                )

                snapshot.sections.single().isVisibleAt(PAGE_START) shouldBe true
                snapshot.sections.single().isVisibleAt(PAGE_START.plus(Duration.ofDays(1))) shouldBe false
                snapshot.endAt shouldBe PAGE_END
            }

            it("버전과 관측 시각으로 새 값인지 가른다") {
                val base = assemble(listOf(sectionOf(listOf(1))), listOf(cardOf(1)))

                base.withVersion(10).isNewerThan(base) shouldBe true
                base.isNewerThan(base.withVersion(10)) shouldBe false
                base.copy(observedAt = observedAt.plusSeconds(1)).isNewerThan(base) shouldBe true
                base.isNewerThan(base) shouldBe false
            }
        }
    })
