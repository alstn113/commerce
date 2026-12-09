package com.commerce.catalog.search.application

import com.commerce.catalog.common.application.exception.ProductSourceUnavailableException
import com.commerce.catalog.common.domain.ProductStatus
import com.commerce.catalog.search.application.dto.FallbackSearchQuery
import com.commerce.catalog.search.application.dto.SearchProductsQuery
import com.commerce.catalog.search.application.exception.InvalidCursorException
import com.commerce.catalog.search.application.exception.ProductSearchUnavailableException
import com.commerce.catalog.search.application.exception.SearchUnavailableException
import com.commerce.catalog.search.domain.FallbackPage
import com.commerce.catalog.search.domain.FallbackReason
import com.commerce.catalog.search.domain.ProductSnapshot
import com.commerce.catalog.search.domain.SearchCandidate
import com.commerce.catalog.search.domain.SearchConfirmation
import com.commerce.catalog.search.domain.SearchCursor
import com.commerce.catalog.search.domain.SearchNotice
import com.commerce.catalog.search.domain.SearchSort
import com.commerce.catalog.search.domain.SearchSource
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.time.Instant

class SearchProductsServiceTest :
    DescribeSpec({
        val now = Instant.parse("2026-11-28T03:00:00Z")
        val searchPolicy = SearchPolicy(candidateMultiplier = 1.5)
        val searchCursorCodec = SearchCursorCodec()

        fun candidate(productId: Long, price: Long = 10_000): SearchCandidate {
            return SearchCandidate(
                productId = productId,
                name = "색인 이름 $productId",
                category = "cat-001",
                price = price,
                primarySortValue = null,
            )
        }

        fun snapshot(
            productId: Long,
            price: Long = 10_000,
            stock: Int = 3,
            status: ProductStatus = ProductStatus.ON_SALE,
        ): ProductSnapshot {
            return ProductSnapshot(
                productId = productId,
                name = "DB 이름 $productId",
                category = "cat-001",
                price = price,
                stock = stock.toLong(),
                status = status,
            )
        }

        fun query(
            keyword: String? = "노트북",
            size: Int = 20,
            cursor: String? = null,
            maxPrice: Long? = null,
        ): SearchProductsQuery {
            return SearchProductsQuery(
                keyword = keyword,
                category = null,
                minPrice = null,
                maxPrice = maxPrice,
                sort = SearchSort.NEWEST,
                size = size,
                cursor = cursor,
            )
        }

        class Fixture {
            val productSearcher = mockk<ProductSearcher>()
            val productConfirmer = mockk<ProductConfirmer>()
            val productFallbackSearcher = mockk<ProductFallbackSearcher>()
            val service = SearchProductsService(
                productSearcher = productSearcher,
                productConfirmer = productConfirmer,
                productFallbackSearcher = productFallbackSearcher,
                searchPolicy = searchPolicy,
                searchCursorCodec = searchCursorCodec,
            )
        }

        describe("검색 응답 재확인") {
            it("DB에서 품절·판매중지·삭제이거나 없는 상품은 빼고 가격은 DB 가격으로 바꾼다") {
                val fixture = Fixture()
                every { fixture.productSearcher.search(any(), null, 30) } returns
                    (1L..5L).map { id -> candidate(id) }
                every { fixture.productConfirmer.confirm(listOf(1, 2, 3, 4, 5)) } returns
                    listOf(
                        snapshot(1, price = 12_000),
                        snapshot(2, stock = 0),
                        snapshot(3, status = ProductStatus.SUSPENDED),
                        snapshot(4, status = ProductStatus.DELETED),
                    )

                val result = fixture.service(query())

                result.items.map { item -> item.productId } shouldBe listOf(1L)
                result.items.single().price shouldBe 12_000
                result.items.single().verified shouldBe true
                result.items.single().soldOut shouldBe false
                result.confirmation shouldBe SearchConfirmation.CONFIRMED
                result.source shouldBe SearchSource.SEARCH
            }

            it("DB 가격이 요청한 가격 범위를 벗어나면 색인 가격이 범위 안이어도 뺀다") {
                val fixture = Fixture()
                every { fixture.productSearcher.search(any(), null, 30) } returns
                    listOf(candidate(1, price = 9_000), candidate(2, price = 9_000))
                every { fixture.productConfirmer.confirm(listOf(1, 2)) } returns
                    listOf(snapshot(1, price = 9_500), snapshot(2, price = 11_000))

                val result = fixture.service(query(maxPrice = 10_000))

                result.items.map { item -> item.productId } shouldBe listOf(1L)
            }

            it("재확인이 안 되면 후보를 색인 값 그대로 verified=false로 돌려준다") {
                val fixture = Fixture()
                every { fixture.productSearcher.search(any(), null, 30) } returns listOf(candidate(1), candidate(2))
                every { fixture.productConfirmer.confirm(any()) } throws
                    ProductSourceUnavailableException("slow")

                val result = fixture.service(query())

                result.confirmation shouldBe SearchConfirmation.UNAVAILABLE
                result.items.map { item -> item.verified } shouldBe listOf(false, false)
                result.items.map { item -> item.soldOut } shouldBe listOf(null, null)
                result.items.first().name shouldBe "색인 이름 1"
            }

            it("size만큼 채우면 마지막으로 돌려준 항목에서 이어지는 커서를 준다") {
                val fixture = Fixture()
                every { fixture.productSearcher.search(any(), null, 3) } returns
                    (1L..3L).map { id -> candidate(id) }
                every { fixture.productConfirmer.confirm(any()) } returns
                    (1L..3L).map { id -> snapshot(id) }

                val result = fixture.service(query(size = 2))
                val cursor = searchCursorCodec.decode(
                    checkNotNull(result.nextCursor),
                    searchCursorCodec.hashOf(query(size = 2)),
                )

                result.items.map { item -> item.productId } shouldBe listOf(1L, 2L)
                cursor.productId shouldBe 2
                cursor.source shouldBe SearchSource.SEARCH
            }

            it("후보가 요청한 수보다 적게 오고 모두 봤으면 다음 커서가 없다") {
                val fixture = Fixture()
                every { fixture.productSearcher.search(any(), null, 30) } returns listOf(candidate(1))
                every { fixture.productConfirmer.confirm(any()) } returns listOf(snapshot(1))

                fixture.service(query()).nextCursor shouldBe null
            }

            it("후보가 전부 걸러져도 후보를 다 봤으면 마지막 후보에서 이어지는 커서를 준다") {
                val fixture = Fixture()
                every { fixture.productSearcher.search(any(), null, 3) } returns
                    (1L..3L).map { id -> candidate(id) }
                every { fixture.productConfirmer.confirm(any()) } returns emptyList()

                val result = fixture.service(query(size = 2))

                result.items.shouldBeEmpty()
                val cursor = searchCursorCodec.decode(
                    checkNotNull(result.nextCursor),
                    searchCursorCodec.hashOf(query(size = 2)),
                )
                cursor.productId shouldBe 3
            }

            it("키워드가 없으면 관련도순 요청을 최신순으로 바꿔 적용하고 표시한다") {
                val fixture = Fixture()
                every { fixture.productSearcher.search(any(), null, 30) } returns emptyList()

                val result = fixture.service(query(keyword = null).copy(sort = SearchSort.RELEVANCE))

                result.appliedSort shouldBe SearchSort.NEWEST
            }
        }

        describe("검색 장애와 DB 폴백") {
            it("검색이 가용성 오류이면 DB 폴백 결과를 degraded로 돌려준다") {
                val fixture = Fixture()
                every { fixture.productSearcher.search(any(), null, 30) } throws
                    ProductSearchUnavailableException(FallbackReason.TIMEOUT)
                val request = query(maxPrice = 20_000).copy(
                    category = "cat-001",
                    minPrice = 1_000,
                    sort = SearchSort.PRICE_ASC,
                )
                val fallbackQuery = FallbackSearchQuery(
                    keyword = "노트북",
                    category = "cat-001",
                    minPrice = 1_000,
                    maxPrice = 20_000,
                    before = null,
                    size = 20,
                )
                every { fixture.productFallbackSearcher.search(fallbackQuery) } returns
                    FallbackPage(items = listOf(snapshot(9)), nextBefore = 9)

                val result = fixture.service(request)

                result.source shouldBe SearchSource.DATABASE
                result.degraded shouldBe true
                result.fallbackReason shouldBe FallbackReason.TIMEOUT
                result.appliedSort shouldBe SearchSort.NEWEST
                result.items.single().verified shouldBe true
                val cursor = searchCursorCodec.decode(
                    checkNotNull(result.nextCursor),
                    searchCursorCodec.hashOf(request),
                )
                cursor.source shouldBe SearchSource.DATABASE
                cursor.productId shouldBe 9
            }

            it("검색 커서로 이어 받던 중 폴백으로 바뀌면 커서를 거절한다") {
                val fixture = Fixture()
                val cursor = SearchCursor(
                    source = SearchSource.SEARCH,
                    queryHash = searchCursorCodec.hashOf(query()),
                    primary = null,
                    productId = 5,
                )
                every { fixture.productSearcher.search(any(), cursor, 30) } throws
                    ProductSearchUnavailableException(FallbackReason.CIRCUIT_OPEN)

                shouldThrow<InvalidCursorException> {
                    fixture.service(query(cursor = searchCursorCodec.encode(cursor)))
                }
                verify(exactly = 0) { fixture.productFallbackSearcher.search(any()) }
            }

            it("검색이 아직 안 되면 폴백 커서는 DB에서 이어 받는다") {
                val fixture = Fixture()
                val cursor = SearchCursor(
                    source = SearchSource.DATABASE,
                    queryHash = searchCursorCodec.hashOf(query()),
                    primary = null,
                    productId = 9,
                )
                every { fixture.productSearcher.search(any(), null, 1) } throws
                    ProductSearchUnavailableException(FallbackReason.CIRCUIT_OPEN)
                every {
                    fixture.productFallbackSearcher.search(match { query -> query.before == 9L && query.size == 20 })
                } returns
                    FallbackPage(items = listOf(snapshot(8)), nextBefore = null)

                val result = fixture.service(query(cursor = searchCursorCodec.encode(cursor)))

                result.source shouldBe SearchSource.DATABASE
                result.fallbackReason shouldBe FallbackReason.CONTINUATION
                result.nextCursor shouldBe null
            }

            it("검색이 정상인데 DB 커서가 오면 거절하고 order 검색 API를 부르지 않는다") {
                val fixture = Fixture()
                val forged = searchCursorCodec.encode(
                    SearchCursor(
                        source = SearchSource.DATABASE,
                        queryHash = searchCursorCodec.hashOf(query()),
                        primary = null,
                        productId = 9,
                    ),
                )
                every { fixture.productSearcher.search(any(), null, 1) } returns listOf(candidate(1))

                shouldThrow<InvalidCursorException> { fixture.service(query(cursor = forged)) }

                verify(exactly = 0) { fixture.productFallbackSearcher.search(any()) }
            }

            it("검색이 정상이면 검색 커서로 계속 이어 받는다") {
                val fixture = Fixture()
                val cursor = SearchCursor(
                    source = SearchSource.SEARCH,
                    queryHash = searchCursorCodec.hashOf(query()),
                    primary = null,
                    productId = 5,
                )
                every { fixture.productSearcher.search(any(), cursor, 30) } returns listOf(candidate(4), candidate(3))
                every { fixture.productConfirmer.confirm(listOf(4, 3)) } returns listOf(snapshot(4), snapshot(3))

                val result = fixture.service(query(cursor = searchCursorCodec.encode(cursor)))

                result.source shouldBe SearchSource.SEARCH
                result.items.map { item -> item.productId } shouldBe listOf(4L, 3L)
                verify(exactly = 0) { fixture.productFallbackSearcher.search(any()) }
            }

            it("한 글자 검색어나 검색어가 없는 요청은 폴백에서 빈 결과와 안내를 준다") {
                val fixture = Fixture()
                every { fixture.productSearcher.search(any(), null, 30) } throws
                    ProductSearchUnavailableException(FallbackReason.ERROR)

                val shortResult = fixture.service(query(keyword = "랩"))
                val missingResult = fixture.service(query(keyword = null))

                listOf(shortResult, missingResult).forEach { result ->
                    result.items.shouldBeEmpty()
                    result.degraded shouldBe true
                    result.notice shouldBe SearchNotice.QUERY_TOO_SHORT_FOR_FALLBACK
                }
                verify(exactly = 0) { fixture.productFallbackSearcher.search(any()) }
            }

            it("폴백도 못 쓰면 검색 불가로 거절한다") {
                val fixture = Fixture()
                every { fixture.productSearcher.search(any(), null, 30) } throws
                    ProductSearchUnavailableException(FallbackReason.ERROR)
                every { fixture.productFallbackSearcher.search(any()) } throws
                    ProductSourceUnavailableException("busy")

                shouldThrow<SearchUnavailableException> { fixture.service(query()) }
            }
        }
    })
