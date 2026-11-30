package com.commerce.order.ordering.application

import com.commerce.order.ordering.application.dto.ProductSalesPageResult
import com.commerce.order.ordering.application.dto.ProductSalesQuery
import com.commerce.order.ordering.application.exception.InvalidProductSalesQueryException
import com.commerce.order.ordering.domain.ProductSalesCursor
import io.github.resilience4j.bulkhead.BulkheadRegistry
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.time.Duration
import java.time.Instant

class ListProductSalesServiceTest :
    DescribeSpec({
        val from = Instant.parse("2026-11-26T03:00:00Z")
        val policy = ProductSalesPolicy(
            maxWindow = Duration.ofHours(24),
            defaultPageOrders = 2_000,
            maxPageOrders = 5_000,
            maxTopLimit = 500,
            pageConcurrency = 2,
            topConcurrency = 1,
            queryTimeout = Duration.ofSeconds(10),
        )
        val emptyPage = ProductSalesPageResult(items = emptyList(), nextCursor = null)

        fun queryOf(
            to: Instant = from.plusSeconds(60),
            cursor: String? = null,
            pageOrders: Int? = null,
        ): ProductSalesQuery {
            return ProductSalesQuery(
                from = from,
                to = to,
                cursor = cursor,
                pageOrders = pageOrders,
            )
        }

        describe("판매 집계 쪽 읽기") {
            it("쪽 크기를 주지 않으면 기본값으로 읽는다") {
                val productSalesRepository = mockk<ProductSalesRepository>()
                every { productSalesRepository.findSalesPage(from, from.plusSeconds(60), null, 2_000) } returns
                    emptyPage
                val listProductSalesService = ListProductSalesService(
                    productSalesRepository = productSalesRepository,
                    productSalesLimitHandler = ProductSalesLimitHandler(policy, BulkheadRegistry.ofDefaults()),
                    productSalesPolicy = policy,
                )

                listProductSalesService(queryOf()) shouldBe emptyPage
            }

            it("잘못된 입력은 저장소를 부르기 전에 거절한다") {
                val productSalesRepository = mockk<ProductSalesRepository>()
                val listProductSalesService = ListProductSalesService(
                    productSalesRepository = productSalesRepository,
                    productSalesLimitHandler = ProductSalesLimitHandler(policy, BulkheadRegistry.ofDefaults()),
                    productSalesPolicy = policy,
                )
                val invalidQueries = listOf(
                    queryOf(to = from),
                    queryOf(to = from.minusSeconds(1)),
                    queryOf(to = from.plus(Duration.ofHours(24)).plusNanos(1)),
                    queryOf(pageOrders = 0),
                    queryOf(pageOrders = 5_001),
                    queryOf(cursor = "not a cursor!"),
                )

                invalidQueries.forEach { query ->
                    shouldThrow<InvalidProductSalesQueryException> { listProductSalesService(query) }
                }
                verify(exactly = 0) { productSalesRepository.findSalesPage(any(), any(), any(), any()) }
            }

            it("경계 값은 받아들이고 커서는 읽어서 넘긴다") {
                val productSalesRepository = mockk<ProductSalesRepository>()
                val cursor = ProductSalesCursor(
                    approvedAt = from.plusSeconds(1),
                    attemptId = "a1",
                )
                every {
                    productSalesRepository.findSalesPage(from, from.plus(Duration.ofHours(24)), cursor, 5_000)
                } returns emptyPage
                val listProductSalesService = ListProductSalesService(
                    productSalesRepository = productSalesRepository,
                    productSalesLimitHandler = ProductSalesLimitHandler(policy, BulkheadRegistry.ofDefaults()),
                    productSalesPolicy = policy,
                )

                listProductSalesService(
                    queryOf(to = from.plus(Duration.ofHours(24)), cursor = cursor.encode(), pageOrders = 5_000),
                ) shouldBe emptyPage
            }
        }
    })
