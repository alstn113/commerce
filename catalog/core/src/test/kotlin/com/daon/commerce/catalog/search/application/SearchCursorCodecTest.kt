package com.daon.commerce.catalog.search.application

import com.daon.commerce.catalog.search.application.dto.SearchProductsQuery
import com.daon.commerce.catalog.search.application.exception.InvalidCursorException
import com.daon.commerce.catalog.search.domain.SearchCursor
import com.daon.commerce.catalog.search.domain.SearchSort
import com.daon.commerce.catalog.search.domain.SearchSource
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import java.util.Base64

class SearchCursorCodecTest :
    DescribeSpec({
        val query = SearchProductsQuery(
            keyword = "노트북",
            category = null,
            minPrice = null,
            maxPrice = 500_000,
            sort = SearchSort.PRICE_ASC,
            size = 20,
            cursor = null,
        )
        val hash = SearchCursorCodec.hashOf(query)

        fun encoded(text: String): String {
            return Base64.getUrlEncoder().withoutPadding().encodeToString(text.toByteArray(Charsets.UTF_8))
        }

        describe("검색 커서") {
            it("만든 커서를 같은 질의로 다시 읽으면 같은 값이 나온다") {
                val cursor = SearchCursor(
                    source = SearchSource.SEARCH,
                    queryHash = hash,
                    primary = "299000",
                    productId = 42,
                )

                SearchCursorCodec.decode(SearchCursorCodec.encode(cursor), hash) shouldBe cursor
            }

            it("정렬 값이 없는 커서도 왕복한다") {
                val cursor =
                    SearchCursor(source = SearchSource.DATABASE, queryHash = hash, primary = null, productId = 7)

                SearchCursorCodec.decode(SearchCursorCodec.encode(cursor), hash) shouldBe cursor
            }

            it("질의가 하나라도 다르면 해시가 달라 다른 질의의 커서를 받지 않는다") {
                SearchCursorCodec.hashOf(query.copy(keyword = "랩탑")) shouldNotBe hash
                SearchCursorCodec.hashOf(query.copy(sort = SearchSort.PRICE_DESC)) shouldNotBe hash
                SearchCursorCodec.hashOf(query.copy(size = 50)) shouldBe hash
                val cursor = SearchCursor(source = SearchSource.SEARCH, queryHash = hash, primary = "1", productId = 1)

                shouldThrow<InvalidCursorException> {
                    SearchCursorCodec.decode(
                        SearchCursorCodec.encode(cursor),
                        SearchCursorCodec.hashOf(query.copy(keyword = "랩탑")),
                    )
                }
            }

            it("모양이 틀리거나 읽을 수 없는 커서는 거절한다") {
                listOf(
                    "%%%",
                    encoded("SEARCH|$hash|1"),
                    encoded("ELSEWHERE|$hash||1"),
                    encoded("SEARCH|$hash||0"),
                    encoded("SEARCH|$hash||abc"),
                ).forEach { text ->
                    shouldThrow<InvalidCursorException> { SearchCursorCodec.decode(text, hash) }
                }
            }
        }
    })
