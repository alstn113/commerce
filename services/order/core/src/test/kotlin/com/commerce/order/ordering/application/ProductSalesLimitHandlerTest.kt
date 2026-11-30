package com.commerce.order.ordering.application

import com.commerce.order.ordering.application.exception.ProductSalesBusyException
import com.commerce.order.ordering.application.exception.ProductSalesTimeoutException
import io.github.resilience4j.bulkhead.BulkheadRegistry
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import org.springframework.dao.QueryTimeoutException
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class ProductSalesLimitHandlerTest :
    DescribeSpec({
        fun handlerOf(
            pageConcurrency: Int,
            topConcurrency: Int,
            bulkheadRegistry: BulkheadRegistry = BulkheadRegistry.ofDefaults(),
        ): ProductSalesLimitHandler {
            return ProductSalesLimitHandler(
                ProductSalesPolicy(
                    maxWindow = Duration.ofHours(24),
                    defaultPageOrders = 2_000,
                    maxPageOrders = 5_000,
                    maxTopLimit = 500,
                    pageConcurrency = pageConcurrency,
                    topConcurrency = topConcurrency,
                    queryTimeout = Duration.ofSeconds(10),
                ),
                bulkheadRegistry,
            )
        }

        describe("집계 동시 실행 상한") {
            it("상한만큼 돌고 있으면 새 실행은 기다리지 않고 거절하고 끝난 자리는 다시 쓴다") {
                val handler = handlerOf(pageConcurrency = 2, topConcurrency = 1)
                val started = CountDownLatch(2)
                val release = CountDownLatch(1)
                val pool = Executors.newFixedThreadPool(2)
                val running = (1..2).map { slot ->
                    pool.submit<Int> {
                        handler.runPage {
                            started.countDown()
                            release.await()
                            slot
                        }
                    }
                }
                started.await(5, TimeUnit.SECONDS) shouldBe true

                shouldThrow<ProductSalesBusyException> { handler.runPage { 1 } }
                release.countDown()
                running.forEach { job -> job.get(5, TimeUnit.SECONDS) }
                pool.shutdown()

                handler.runPage { 7 } shouldBe 7
            }

            it("종류마다 상한이 따로라 페이지가 가득 차도 상위 집계는 돈다") {
                val handler = handlerOf(pageConcurrency = 1, topConcurrency = 1)
                val started = CountDownLatch(1)
                val release = CountDownLatch(1)
                val pool = Executors.newSingleThreadExecutor()
                val running = pool.submit<Int> {
                    handler.runPage {
                        started.countDown()
                        release.await()
                        1
                    }
                }
                started.await(5, TimeUnit.SECONDS) shouldBe true

                handler.runTop { 3 } shouldBe 3
                release.countDown()
                running.get(5, TimeUnit.SECONDS)
                pool.shutdown()
            }

            it("쿼리 기한을 넘기면 시간 초과로 바꾸고 자리를 돌려준다") {
                val handler = handlerOf(pageConcurrency = 1, topConcurrency = 1)

                shouldThrow<ProductSalesTimeoutException> {
                    handler.runTop<Int> { throw QueryTimeoutException("timeout") }
                }

                handler.runTop { 5 } shouldBe 5
            }

            it("몫마다 이름 붙은 격벽에 정책의 상한을 걸어 포화를 지표로 볼 수 있게 한다") {
                val bulkheadRegistry = BulkheadRegistry.ofDefaults()
                handlerOf(pageConcurrency = 2, topConcurrency = 3, bulkheadRegistry = bulkheadRegistry)

                bulkheadRegistry.allBulkheads.associate { bulkhead ->
                    bulkhead.name to bulkhead.bulkheadConfig.maxConcurrentCalls
                } shouldBe mapOf("product-sales-page" to 2, "product-sales-top" to 3)
            }

            it("집계가 다른 예외로 실패해도 자리를 돌려준다") {
                val handler = handlerOf(pageConcurrency = 1, topConcurrency = 1)

                shouldThrow<IllegalStateException> { handler.runPage<Int> { error("boom") } }

                handler.runPage { 5 } shouldBe 5
            }
        }
    })
