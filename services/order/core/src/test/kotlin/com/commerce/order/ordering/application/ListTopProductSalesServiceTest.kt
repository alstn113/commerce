package com.commerce.order.ordering.application

import com.commerce.order.ordering.application.dto.ProductSaleResult
import com.commerce.order.ordering.application.dto.TopProductSalesQuery
import com.commerce.order.ordering.application.exception.InvalidProductSalesQueryException
import io.github.resilience4j.bulkhead.BulkheadRegistry
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.time.Duration
import java.time.Instant

class ListTopProductSalesServiceTest :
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

        describe("상위 판매 읽기") {
            it("한도 안의 입력은 저장소 결과를 그대로 준다") {
                val productSalesRepository = mockk<ProductSalesRepository>()
                val sales = listOf(ProductSaleResult(productId = 1, quantity = 9))
                every { productSalesRepository.findTopSales(from, from.plusSeconds(60), 500) } returns sales
                val listTopProductSalesService = ListTopProductSalesService(
                    productSalesRepository = productSalesRepository,
                    productSalesLimitHandler = ProductSalesLimitHandler(policy, BulkheadRegistry.ofDefaults()),
                    productSalesPolicy = policy,
                )

                listTopProductSalesService(
                    TopProductSalesQuery(from = from, to = from.plusSeconds(60), limit = 500),
                ) shouldBe sales
            }

            it("창이나 limit가 한도를 벗어나면 저장소를 부르기 전에 거절한다") {
                val productSalesRepository = mockk<ProductSalesRepository>()
                val listTopProductSalesService = ListTopProductSalesService(
                    productSalesRepository = productSalesRepository,
                    productSalesLimitHandler = ProductSalesLimitHandler(policy, BulkheadRegistry.ofDefaults()),
                    productSalesPolicy = policy,
                )
                val invalidQueries = listOf(
                    TopProductSalesQuery(from = from, to = from, limit = 10),
                    TopProductSalesQuery(from = from, to = from.plus(Duration.ofHours(25)), limit = 10),
                    TopProductSalesQuery(from = from, to = from.plusSeconds(60), limit = 0),
                    TopProductSalesQuery(from = from, to = from.plusSeconds(60), limit = 501),
                )

                invalidQueries.forEach { query ->
                    shouldThrow<InvalidProductSalesQueryException> { listTopProductSalesService(query) }
                }
                verify(exactly = 0) { productSalesRepository.findTopSales(any(), any(), any()) }
            }
        }
    })
