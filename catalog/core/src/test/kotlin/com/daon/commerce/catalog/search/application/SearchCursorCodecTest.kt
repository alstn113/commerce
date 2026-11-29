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
        val fakeSigner = FakeCursorSigner("service-secret")
        val codec = SearchCursorCodec(fakeSigner)
        val hash = codec.hashOf(query)

        fun base64Of(text: String): String {
            return Base64.getUrlEncoder().withoutPadding().encodeToString(text.toByteArray(Charsets.UTF_8))
        }

        fun signed(payload: String): String {
            return "${base64Of(payload)}.${fakeSigner.sign(payload)}"
        }

        describe("검색 커서") {
            it("만든 커서를 같은 질의로 다시 읽으면 같은 값이 나온다") {
                val cursor = SearchCursor(
                    source = SearchSource.SEARCH,
                    queryHash = hash,
                    primary = "299000",
                    productId = 42,
                )

                codec.decode(codec.encode(cursor), hash) shouldBe cursor
            }

            it("정렬 값이 없는 커서도 왕복한다") {
                val cursor =
                    SearchCursor(source = SearchSource.DATABASE, queryHash = hash, primary = null, productId = 7)

                codec.decode(codec.encode(cursor), hash) shouldBe cursor
            }

            it("질의가 하나라도 다르면 해시가 달라 다른 질의의 커서를 받지 않는다") {
                codec.hashOf(query.copy(keyword = "랩탑")) shouldNotBe hash
                codec.hashOf(query.copy(sort = SearchSort.PRICE_DESC)) shouldNotBe hash
                codec.hashOf(query.copy(size = 50)) shouldBe hash
                codec.hashOf(query.copy(category = null)) shouldNotBe codec.hashOf(query.copy(category = "null"))
                codec.hashOf(query.copy(keyword = "a", category = "b")) shouldNotBe
                    codec.hashOf(query.copy(keyword = "a;1:b", category = null))
                val cursor = SearchCursor(source = SearchSource.SEARCH, queryHash = hash, primary = "1", productId = 1)

                shouldThrow<InvalidCursorException> {
                    codec.decode(codec.encode(cursor), codec.hashOf(query.copy(keyword = "랩탑")))
                }
            }

            it("서명하지 않았거나 다른 키로 서명했거나 내용을 바꾼 커서는 거절한다") {
                val cursor = SearchCursor(source = SearchSource.SEARCH, queryHash = hash, primary = "1", productId = 5)
                val issued = codec.encode(cursor)
                val forgedSource = base64Of("DATABASE|$hash|1|5")
                val otherKey = SearchCursorCodec(FakeCursorSigner("other-secret")).encode(cursor)

                listOf(
                    base64Of("DATABASE|$hash||5"),
                    "$forgedSource.${issued.substringAfter('.')}",
                    "${issued.substringBefore('.')}.",
                    otherKey,
                    "${issued.substringBefore('.')}.${issued.substringAfter('.')}.extra",
                ).forEach { text ->
                    shouldThrow<InvalidCursorException> { codec.decode(text, hash) }
                }
            }

            it("서명이 맞아도 모양이 틀리거나 읽을 수 없는 커서는 거절한다") {
                listOf(
                    "%%%.${fakeSigner.sign("%%%")}",
                    signed("SEARCH|$hash|1"),
                    signed("ELSEWHERE|$hash||1"),
                    signed("SEARCH|$hash||0"),
                    signed("SEARCH|$hash||abc"),
                ).forEach { text ->
                    shouldThrow<InvalidCursorException> { codec.decode(text, hash) }
                }
            }
        }
    })
