package com.daon.commerce.catalog.search.presentation.api.dto

import com.daon.commerce.catalog.search.domain.SearchSort
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe

class SearchParamsTest :
    DescribeSpec({
        fun params(
            q: String? = null,
            sort: SearchSort? = null,
            size: Int? = null,
        ): SearchParams {
            return SearchParams(
                keyword = q,
                category = null,
                minPrice = null,
                maxPrice = null,
                sort = sort,
                size = size,
                cursor = null,
            )
        }

        describe("검색 요청 변환") {
            it("검색어 앞뒤 공백을 지우고 공백뿐이면 검색어 없음으로 본다") {
                params(q = "  노트북  ").toQuery().keyword shouldBe "노트북"
                params(q = "   ").toQuery().keyword shouldBe null
                params(q = null).toQuery().keyword shouldBe null
            }

            it("정렬과 size를 주지 않으면 관련도순 20개다") {
                val query = params().toQuery()

                query.sort shouldBe SearchSort.RELEVANCE
                query.size shouldBe 20
            }

            it("가격 범위는 최소가 최대 이하일 때만 유효하다") {
                SearchParams("a", null, 100, 200, null, null, null).priceRangeValid shouldBe true
                SearchParams("a", null, 200, 200, null, null, null).priceRangeValid shouldBe true
                SearchParams("a", null, 300, 200, null, null, null).priceRangeValid shouldBe false
                SearchParams("a", null, 300, null, null, null, null).priceRangeValid shouldBe true
            }
        }
    })
