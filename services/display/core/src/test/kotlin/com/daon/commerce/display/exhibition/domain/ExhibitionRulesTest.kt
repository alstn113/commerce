package com.daon.commerce.display.exhibition.domain

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import java.time.Duration

class ExhibitionRulesTest :
    DescribeSpec({
        fun violationOf(sections: List<ExhibitionSection>, title: String = "겨울 맞이 기획전"): String? {
            return ExhibitionRules.violationOf(
                title = title,
                startAt = PAGE_START,
                endAt = PAGE_END,
                sections = sections,
            )
        }

        describe("편성 검증") {
            it("한도 안의 편성은 통과한다") {
                violationOf(listOf(sectionOf(listOf(1, 2, 3)))) shouldBe null
            }

            it("제목이 비었거나 100자를 넘으면 거절한다") {
                violationOf(emptyList(), title = " ") shouldNotBe null
                violationOf(emptyList(), title = "가".repeat(101)) shouldNotBe null
                violationOf(emptyList(), title = "가".repeat(100)) shouldBe null
            }

            it("시작이 종료와 같거나 뒤면 거절한다") {
                ExhibitionRules.violationOf("제목", PAGE_END, PAGE_START, emptyList()) shouldNotBe null
                ExhibitionRules.violationOf("제목", PAGE_START, PAGE_START, emptyList()) shouldNotBe null
            }

            it("구좌는 12개까지다") {
                violationOf((1..12).map { index -> sectionOf(listOf(index.toLong()), sortOrder = index) }) shouldBe null
                violationOf((1..13).map { index -> sectionOf(listOf(index.toLong()), sortOrder = index) }) shouldNotBe
                    null
            }

            it("구좌당 상품은 50개까지다") {
                violationOf(listOf(sectionOf((1L..50L).toList()))) shouldBe null
                violationOf(listOf(sectionOf((1L..51L).toList()))) shouldNotBe null
            }

            it("지면 전체 상품은 200개까지다") {
                val fourSections = (0 until 4).map { index ->
                    sectionOf(((index * 50 + 1L)..((index + 1) * 50L)).toList(), sortOrder = index)
                }
                val tooMany = fourSections + sectionOf(listOf(999L), sortOrder = 4)

                violationOf(fourSections) shouldBe null
                violationOf(tooMany) shouldNotBe null
            }

            it("구좌 창은 지면 창 안에 있어야 한다") {
                violationOf(listOf(sectionOf(listOf(1), endAt = PAGE_END.plus(Duration.ofSeconds(1))))) shouldNotBe null
                violationOf(listOf(sectionOf(listOf(1), startAt = PAGE_START.minus(Duration.ofSeconds(1))))) shouldNotBe
                    null
            }

            it("한 구좌의 같은 상품과 0 이하 상품 번호는 거절한다") {
                violationOf(listOf(sectionOf(listOf(1, 1)))) shouldNotBe null
                violationOf(listOf(sectionOf(listOf(0)))) shouldNotBe null
                violationOf(listOf(sectionOf(listOf(1)), sectionOf(listOf(1), sortOrder = 2))) shouldBe null
            }

            it("구좌 순서가 음수이거나 구좌 창이 뒤집히면 거절한다") {
                violationOf(listOf(sectionOf(listOf(1), sortOrder = -1))) shouldNotBe null
                violationOf(listOf(sectionOf(listOf(1), startAt = PAGE_END, endAt = PAGE_END))) shouldNotBe null
            }
        }
    })
