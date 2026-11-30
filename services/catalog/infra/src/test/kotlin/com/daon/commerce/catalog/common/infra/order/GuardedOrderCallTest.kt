package com.daon.commerce.catalog.common.infra.order

import com.daon.commerce.catalog.common.application.exception.ProductSourceUnavailableException
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class GuardedOrderCallTest :
    DescribeSpec({
        fun registry(): CircuitBreakerRegistry {
            return CircuitBreakerRegistry.of(
                CircuitBreakerConfig
                    .custom()
                    .slidingWindowSize(4)
                    .minimumNumberOfCalls(2)
                    .failureRateThreshold(50f)
                    .waitDurationInOpenState(Duration.ofMinutes(1))
                    .recordExceptions(ProductSourceUnavailableException::class.java)
                    .build(),
            )
        }

        describe("order 호출 격벽") {
            it("동시 호출이 상한을 넘으면 기다리지 않고 바로 사용 불가로 거절한다") {
                val guarded = GuardedOrderCall(registry(), "order-test", maxConcurrent = 1)
                val inside = CountDownLatch(1)
                val release = CountDownLatch(1)
                val executor = Executors.newSingleThreadExecutor()
                val holding = executor.submit {
                    guarded.execute {
                        inside.countDown()
                        release.await(10, TimeUnit.SECONDS)
                    }
                }
                inside.await(10, TimeUnit.SECONDS) shouldBe true

                shouldThrow<ProductSourceUnavailableException> { guarded.execute { "second" } }

                release.countDown()
                holding.get(10, TimeUnit.SECONDS)
                guarded.execute { "after release" } shouldBe "after release"
                executor.shutdown()
            }

            it("실패가 쌓여 서킷이 열리면 호출하지 않고 사용 불가로 거절한다") {
                val guarded = GuardedOrderCall(registry(), "order-test", maxConcurrent = 4)
                var calls = 0
                repeat(2) {
                    shouldThrow<ProductSourceUnavailableException> {
                        guarded.execute {
                            calls += 1
                            throw ProductSourceUnavailableException("down")
                        }
                    }
                }

                shouldThrow<ProductSourceUnavailableException> { guarded.execute { calls += 1 } }

                calls shouldBe 2
            }
        }
    })
