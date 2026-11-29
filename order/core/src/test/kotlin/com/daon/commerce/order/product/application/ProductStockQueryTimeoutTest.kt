package com.daon.commerce.order.product.application

import com.daon.commerce.order.product.application.dto.ListProductsQuery
import com.daon.commerce.order.product.application.dto.LookupDisplayProductsQuery
import com.daon.commerce.order.product.application.dto.LookupProductsQuery
import com.daon.commerce.order.product.application.dto.ScanProductsQuery
import com.daon.commerce.order.product.application.dto.SearchProductsQuery
import com.daon.commerce.order.product.application.port.ProductRepository
import com.daon.commerce.order.product.application.port.SkuRepository
import com.daon.commerce.order.product.domain.Product
import com.daon.commerce.order.product.domain.ProductSearchStrategy
import com.daon.commerce.order.product.domain.ProductStatus
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.springframework.transaction.PlatformTransactionManager
import java.time.Duration

class ProductStockQueryTimeoutTest :
    DescribeSpec({
        val lookupTimeout = Duration.ofSeconds(1)
        val queryTimeout = Duration.ofSeconds(3)
        val product = Product(
            id = 1,
            name = "상품",
            category = "uncategorized",
            price = 1_000,
            optionNames = emptyList(),
            status = ProductStatus.ON_SALE,
            version = 1,
        )

        class Fixture {
            val timeouts = mutableListOf<Duration>()
            val productRepository = mockk<ProductRepository>()
            val productReadPolicy = ProductReadPolicy(
                lookupConcurrency = 1,
                scanConcurrency = 1,
                searchConcurrency = 1,
                displayConcurrency = 1,
                queryTimeout = queryTimeout,
                lookupQueryTimeout = lookupTimeout,
            )
            val productReadLimitHandler = ProductReadLimitHandler(
                productReadPolicy = productReadPolicy,
                transactionManager = mockk<PlatformTransactionManager>(relaxed = true),
            )
            val productResultHandler: ProductResultHandler

            init {
                val skuRepository = mockk<SkuRepository>()
                every { skuRepository.availableStockOf(any(), capture(timeouts)) } returns mapOf(1L to 5)
                every { productRepository.findAll(any()) } returns listOf(product)
                every { productRepository.findOnSale(any(), any(), any()) } returns listOf(product)
                every { productRepository.scan(any(), any()) } returns listOf(product)
                every { productRepository.searchOnSale(any()) } returns listOf(product)
                productResultHandler = ProductResultHandler(skuRepository)
            }
        }

        describe("상품 읽기의 SKU 재고 합 쿼리 기한") {
            it("상품 조회·전시 조회·공개 목록은 조회 기한을 쓴다") {
                val fixture = Fixture()
                LookupProductsService(
                    productRepository = fixture.productRepository,
                    productReadLimitHandler = fixture.productReadLimitHandler,
                    productResultHandler = fixture.productResultHandler,
                    productReadPolicy = fixture.productReadPolicy,
                )(LookupProductsQuery(productIds = listOf(1)))
                LookupDisplayProductsService(
                    productRepository = fixture.productRepository,
                    productReadLimitHandler = fixture.productReadLimitHandler,
                    productResultHandler = fixture.productResultHandler,
                    productReadPolicy = fixture.productReadPolicy,
                )(LookupDisplayProductsQuery(productIds = listOf(1)))
                ListProductsService(
                    productRepository = fixture.productRepository,
                    productReadLimitHandler = fixture.productReadLimitHandler,
                    productResultHandler = fixture.productResultHandler,
                    productReadPolicy = fixture.productReadPolicy,
                )(ListProductsQuery(category = null, before = null, size = 20))

                fixture.timeouts shouldBe listOf(lookupTimeout, lookupTimeout, lookupTimeout)
            }

            it("재색인 순회와 DB 폴백 검색은 큰 쪽을 읽으므로 일반 쿼리 기한을 쓴다") {
                val fixture = Fixture()
                ScanProductsService(
                    productRepository = fixture.productRepository,
                    productReadLimitHandler = fixture.productReadLimitHandler,
                    productResultHandler = fixture.productResultHandler,
                    productReadPolicy = fixture.productReadPolicy,
                )(ScanProductsQuery(afterId = 0, size = 1_000))
                SearchProductsByDatabaseService(
                    productRepository = fixture.productRepository,
                    productReadLimitHandler = fixture.productReadLimitHandler,
                    productResultHandler = fixture.productResultHandler,
                    productReadPolicy = fixture.productReadPolicy,
                )(
                    SearchProductsQuery(
                        keyword = "상품",
                        strategy = ProductSearchStrategy.LIKE,
                        category = null,
                        minPrice = null,
                        maxPrice = null,
                        before = null,
                        size = 20,
                    ),
                )

                fixture.timeouts shouldBe listOf(queryTimeout, queryTimeout)
            }
        }
    })
