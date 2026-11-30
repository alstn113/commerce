package com.commerce.catalog.common.infra.order

import com.commerce.catalog.common.application.exception.ProductSourceUnavailableException
import io.github.resilience4j.bulkhead.BulkheadConfig
import io.github.resilience4j.bulkhead.BulkheadRegistry
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry
import io.github.resilience4j.micrometer.tagged.TaggedBulkheadMetricsPublisher
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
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

        fun guardedOf(
            maxConcurrent: Int,
            bulkheadRegistry: BulkheadRegistry = BulkheadRegistry.ofDefaults(),
        ): GuardedOrderCall {
            return GuardedOrderCall(
                circuitBreakerRegistry = registry(),
                bulkheadRegistry = bulkheadRegistry,
                circuitName = "order-test",
                maxConcurrent = maxConcurrent,
            )
        }

        describe("order 호출 격벽") {
            it("동시 호출이 상한을 넘으면 기다리지 않고 바로 사용 불가로 거절한다") {
                val guarded = guardedOf(maxConcurrent = 1)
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

            it("남은 자리는 resilience4j.bulkhead 지표로 보인다") {
                val meterRegistry = SimpleMeterRegistry()
                val bulkheadRegistry = BulkheadRegistry.of(
                    BulkheadConfig.ofDefaults(),
                    TaggedBulkheadMetricsPublisher(meterRegistry),
                )
                val guarded = guardedOf(maxConcurrent = 2, bulkheadRegistry = bulkheadRegistry)

                fun gaugeValue(metric: String): Double {
                    return meterRegistry
                        .get(metric)
                        .tag("name", "order-test")
                        .gauge()
                        .value()
                }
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

                gaugeValue("resilience4j.bulkhead.max.allowed.concurrent.calls") shouldBe 2.0
                gaugeValue("resilience4j.bulkhead.available.concurrent.calls") shouldBe 1.0

                release.countDown()
                holding.get(10, TimeUnit.SECONDS)
                gaugeValue("resilience4j.bulkhead.available.concurrent.calls") shouldBe 2.0
                executor.shutdown()
            }

            it("실패가 쌓여 서킷이 열리면 호출하지 않고 사용 불가로 거절한다") {
                val guarded = guardedOf(maxConcurrent = 4)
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
