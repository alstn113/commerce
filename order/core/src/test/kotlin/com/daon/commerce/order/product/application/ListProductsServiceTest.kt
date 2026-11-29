package com.daon.commerce.order.product.application

import com.daon.commerce.order.product.application.dto.ListProductsQuery
import com.daon.commerce.order.product.application.exception.ProductReadBusyException
import com.daon.commerce.order.product.application.port.ProductRepository
import com.daon.commerce.order.product.application.port.SkuRepository
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.springframework.transaction.PlatformTransactionManager
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class ListProductsServiceTest :
    DescribeSpec({
        describe("공개 상품 목록") {
            it("내부 상품 조회와 같은 조회 상한을 써서 상한만큼 돌고 있으면 기다리지 않고 거절한다") {
                val productRepository = mockk<ProductRepository>()
                val started = CountDownLatch(1)
                val release = CountDownLatch(1)
                every { productRepository.findOnSale(any(), any(), any()) } answers {
                    started.countDown()
                    release.await(10, TimeUnit.SECONDS)
                    emptyList()
                }
                val productReadPolicy = ProductReadPolicy(
                    lookupConcurrency = 1,
                    scanConcurrency = 1,
                    searchConcurrency = 1,
                    displayConcurrency = 1,
                    queryTimeout = Duration.ofSeconds(3),
                    lookupQueryTimeout = Duration.ofSeconds(1),
                )
                val productReadLimitHandler = ProductReadLimitHandler(
                    productReadPolicy = productReadPolicy,
                    transactionManager = mockk<PlatformTransactionManager>(relaxed = true),
                )
                val service = ListProductsService(
                    productRepository = productRepository,
                    productReadLimitHandler = productReadLimitHandler,
                    productResultHandler = ProductResultHandler(mockk<SkuRepository>()),
                    productReadPolicy = productReadPolicy,
                )
                val query = ListProductsQuery(category = null, before = null, size = 20)
                val pool = Executors.newSingleThreadExecutor()

                val running = pool.submit<Int> { service(query).items.size }
                started.await(5, TimeUnit.SECONDS) shouldBe true
                shouldThrow<ProductReadBusyException> { service(query) }
                shouldThrow<ProductReadBusyException> { productReadLimitHandler.runLookup { 1 } }
                productReadLimitHandler.runScan { 2 } shouldBe 2
                release.countDown()

                running.get(5, TimeUnit.SECONDS) shouldBe 0
                pool.shutdown()
            }
        }
    })
