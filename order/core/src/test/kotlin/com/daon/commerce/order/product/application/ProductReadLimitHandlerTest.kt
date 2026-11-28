package com.daon.commerce.order.product.application

import com.daon.commerce.order.product.application.exception.ProductReadBusyException
import com.daon.commerce.order.product.application.exception.ProductReadTimeoutException
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.springframework.dao.QueryTimeoutException
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.TransactionStatus
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class ProductReadLimitHandlerTest :
    DescribeSpec({
        fun handlerOf(
            lookupConcurrency: Int = 2,
            scanConcurrency: Int = 1,
            searchConcurrency: Int = 1,
            transactionManager: PlatformTransactionManager = mockk<PlatformTransactionManager>(relaxed = true),
        ): ProductReadLimitHandler {
            return ProductReadLimitHandler(
                productReadPolicy = ProductReadPolicy(
                    lookupConcurrency = lookupConcurrency,
                    scanConcurrency = scanConcurrency,
                    searchConcurrency = searchConcurrency,
                    queryTimeout = Duration.ofSeconds(3),
                    lookupQueryTimeout = Duration.ofSeconds(1),
                ),
                transactionManager = transactionManager,
            )
        }

        describe("내부 상품 읽기 동시 실행 상한") {
            it("상한만큼 돌고 있으면 새 실행은 기다리지 않고 거절하고 끝난 자리는 다시 쓴다") {
                val handler = handlerOf(lookupConcurrency = 2)
                val started = CountDownLatch(2)
                val release = CountDownLatch(1)
                val pool = Executors.newFixedThreadPool(2)
                val running = (1..2).map { slot ->
                    pool.submit<Int> {
                        handler.runLookup {
                            started.countDown()
                            release.await()
                            slot
                        }
                    }
                }
                started.await(5, TimeUnit.SECONDS) shouldBe true

                shouldThrow<ProductReadBusyException> { handler.runLookup { 1 } }
                release.countDown()
                running.forEach { job -> job.get(5, TimeUnit.SECONDS) }
                pool.shutdown()

                handler.runLookup { 7 } shouldBe 7
            }

            it("종류마다 상한이 따로라 순회가 가득 차도 조회와 검색은 돈다") {
                val handler = handlerOf(scanConcurrency = 1)
                val started = CountDownLatch(1)
                val release = CountDownLatch(1)
                val pool = Executors.newSingleThreadExecutor()
                val running = pool.submit<Int> {
                    handler.runScan {
                        started.countDown()
                        release.await()
                        1
                    }
                }
                started.await(5, TimeUnit.SECONDS) shouldBe true

                shouldThrow<ProductReadBusyException> { handler.runScan { 2 } }
                handler.runLookup { 3 } shouldBe 3
                handler.runSearch { 4 } shouldBe 4
                release.countDown()
                running.get(5, TimeUnit.SECONDS)
                pool.shutdown()
            }

            it("쿼리 기한을 넘기면 시간 초과로 바꾸고 자리를 돌려준다") {
                val handler = handlerOf(searchConcurrency = 1)

                shouldThrow<ProductReadTimeoutException> {
                    handler.runSearch<Int> { throw QueryTimeoutException("timeout") }
                }

                handler.runSearch { 5 } shouldBe 5
            }

            it("읽기는 읽기 전용 REPEATABLE_READ 트랜잭션 하나에서 돌고 거절된 요청은 트랜잭션을 열지 않는다") {
                val opened = mutableListOf<TransactionDefinition>()
                val transactionManager = mockk<PlatformTransactionManager>(relaxed = true)
                every { transactionManager.getTransaction(capture(opened)) } returns
                    mockk<TransactionStatus>(relaxed = true)
                val handler = handlerOf(
                    lookupConcurrency = 1,
                    transactionManager = transactionManager,
                )
                val started = CountDownLatch(1)
                val release = CountDownLatch(1)
                val pool = Executors.newSingleThreadExecutor()
                val running = pool.submit<Int> {
                    handler.runLookup {
                        started.countDown()
                        release.await()
                        1
                    }
                }
                started.await(5, TimeUnit.SECONDS) shouldBe true

                shouldThrow<ProductReadBusyException> { handler.runLookup { 2 } }
                opened.size shouldBe 1
                release.countDown()
                running.get(5, TimeUnit.SECONDS)
                pool.shutdown()

                opened.single().isReadOnly shouldBe true
                opened.single().isolationLevel shouldBe TransactionDefinition.ISOLATION_REPEATABLE_READ
            }

            it("다른 예외로 실패해도 자리를 돌려준다") {
                val handler = handlerOf(scanConcurrency = 1)

                shouldThrow<IllegalStateException> { handler.runScan<Int> { error("boom") } }

                handler.runScan { 5 } shouldBe 5
            }
        }
    })
