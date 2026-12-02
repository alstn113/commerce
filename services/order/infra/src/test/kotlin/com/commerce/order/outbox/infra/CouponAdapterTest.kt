package com.commerce.order.outbox.infra

import com.commerce.order.outbox.domain.ApplicableCoupon
import com.commerce.order.outbox.domain.DiscountCalculation
import com.commerce.order.outbox.domain.ReserveResult
import com.commerce.order.outbox.infra.coupon.CouponAdapter
import com.commerce.order.outbox.infra.coupon.CouponClient
import com.commerce.order.outbox.infra.coupon.CouponUnavailableException
import com.commerce.order.outbox.infra.coupon.config.CouponDiscountProperties
import com.commerce.order.outbox.infra.coupon.dto.CouponDiscountsResponse
import com.commerce.order.outbox.infra.coupon.dto.CouponUsageResponse
import io.github.resilience4j.bulkhead.BulkheadConfig
import io.github.resilience4j.bulkhead.BulkheadRegistry
import io.github.resilience4j.circuitbreaker.CircuitBreaker
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry
import io.github.resilience4j.micrometer.tagged.TaggedBulkheadMetricsPublisher
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.springframework.http.ResponseEntity
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class CouponAdapterTest :
    DescribeSpec({
        val couponClient = mockk<CouponClient>()
        val httpCouponAdapter = CouponAdapter(
            couponClient = couponClient,
            circuitBreakerRegistry = CircuitBreakerRegistry.ofDefaults(),
            bulkheadRegistry = BulkheadRegistry.ofDefaults(),
            couponDiscountProperties = CouponDiscountProperties(),
        )

        fun respond(status: Int, body: CouponUsageResponse) {
            every { couponClient.reserve(userCouponId = any(), request = any()) } returns
                ResponseEntity.status(status).body(body)
        }

        fun reserve(): ReserveResult {
            return httpCouponAdapter.reserve(
                userCouponId = 1,
                orderId = 1,
                attemptId = "a",
                userId = 1,
                finalOrderAmount = 20_000,
            )
        }

        describe("reserve") {
            it("200은 예약, 4xx는 거절, 5xx·응답 없음은 모름으로 본다") {
                respond(status = 200, body = CouponUsageResponse(usageId = "a_1", discountAmount = 3000))
                reserve() shouldBe ReserveResult.Reserved(usageId = "a_1", discountAmount = 3000)
                respond(status = 409, body = CouponUsageResponse(code = "COUPON_HELD"))
                reserve() shouldBe ReserveResult.Refused(status = 409, reason = "COUPON_HELD")
                respond(status = 503, body = CouponUsageResponse())
                reserve() shouldBe ReserveResult.Unknown
                every { couponClient.reserve(userCouponId = any(), request = any()) } throws
                    CouponUnavailableException()
                reserve() shouldBe ReserveResult.Unknown
            }
        }

        describe("calculate") {
            val expiresAt = Instant.parse("2026-12-26T03:00:00Z")
            val body = CouponDiscountsResponse(
                coupons = listOf(
                    CouponDiscountsResponse.Coupon(
                        userCouponId = 9,
                        name = "3천원 할인",
                        discountType = "FIXED",
                        discountValue = 3_000,
                        minOrderAmount = 10_000,
                        expiresAt = expiresAt,
                        discountAmount = 3_000,
                    ),
                ),
            )

            it("200은 해당 사용자와 주문 금액에 적용할 수 있는 쿠폰 목록이다") {
                every {
                    couponClient.getDiscounts(userId = 7, orderAmount = 20_000)
                } returns ResponseEntity.ok(body)

                httpCouponAdapter.calculate(userId = 7, orderAmount = 20_000) shouldBe
                    DiscountCalculation.Calculated(
                        listOf(
                            ApplicableCoupon(
                                userCouponId = 9,
                                name = "3천원 할인",
                                discountType = "FIXED",
                                discountValue = 3_000,
                                maxDiscount = null,
                                minOrderAmount = 10_000,
                                expiresAt = expiresAt,
                                discountAmount = 3_000,
                            ),
                        ),
                    )
            }

            it("4xx·5xx·응답 없음은 모두 계산할 수 없음으로 본다") {
                every { couponClient.getDiscounts(userId = any(), orderAmount = any()) } returns
                    ResponseEntity.status(400).body(CouponDiscountsResponse())
                httpCouponAdapter.calculate(userId = 7, orderAmount = 20_000) shouldBe DiscountCalculation.Unavailable
                every { couponClient.getDiscounts(userId = any(), orderAmount = any()) } returns
                    ResponseEntity.status(503).body(CouponDiscountsResponse())
                httpCouponAdapter.calculate(userId = 7, orderAmount = 20_000) shouldBe DiscountCalculation.Unavailable
                every { couponClient.getDiscounts(userId = any(), orderAmount = any()) } throws
                    CouponUnavailableException()
                httpCouponAdapter.calculate(userId = 7, orderAmount = 20_000) shouldBe DiscountCalculation.Unavailable
            }

            it("서킷이 열려 있으면 보내지 않고 계산할 수 없음으로 본다") {
                val registry = CircuitBreakerRegistry.ofDefaults()
                registry.circuitBreaker(CouponAdapter.CIRCUIT_BREAKER).transitionToOpenState()
                val openAdapter = CouponAdapter(
                    couponClient = couponClient,
                    circuitBreakerRegistry = registry,
                    bulkheadRegistry = BulkheadRegistry.ofDefaults(),
                    couponDiscountProperties = CouponDiscountProperties(),
                )
                every { couponClient.getDiscounts(userId = any(), orderAmount = any()) } returns ResponseEntity.ok(body)

                openAdapter.calculate(userId = 7, orderAmount = 20_000) shouldBe DiscountCalculation.Unavailable
                registry.circuitBreaker(CouponAdapter.CIRCUIT_BREAKER).state shouldBe CircuitBreaker.State.OPEN
            }

            it("동시 호출이 상한을 넘으면 기다리지 않고 보내지 않은 채 계산할 수 없음으로 보고 서킷에는 세지 않는다") {
                val slowClient = mockk<CouponClient>()
                val registry = CircuitBreakerRegistry.ofDefaults()
                val limitedAdapter = CouponAdapter(
                    couponClient = slowClient,
                    circuitBreakerRegistry = registry,
                    bulkheadRegistry = BulkheadRegistry.ofDefaults(),
                    couponDiscountProperties = CouponDiscountProperties(concurrency = 1),
                )
                val inside = CountDownLatch(1)
                val release = CountDownLatch(1)
                every { slowClient.getDiscounts(userId = any(), orderAmount = any()) } answers {
                    inside.countDown()
                    release.await(10, TimeUnit.SECONDS)
                    ResponseEntity.ok(body)
                }
                val executor = Executors.newSingleThreadExecutor()
                val holding = executor.submit<DiscountCalculation> {
                    limitedAdapter.calculate(userId = 7, orderAmount = 20_000)
                }
                inside.await(10, TimeUnit.SECONDS) shouldBe true

                limitedAdapter.calculate(userId = 8, orderAmount = 20_000) shouldBe DiscountCalculation.Unavailable

                verify(exactly = 1) { slowClient.getDiscounts(userId = any(), orderAmount = any()) }
                release.countDown()
                holding.get(10, TimeUnit.SECONDS).shouldBeInstanceOf<DiscountCalculation.Calculated>()
                limitedAdapter
                    .calculate(userId = 9, orderAmount = 20_000)
                    .shouldBeInstanceOf<DiscountCalculation.Calculated>()
                registry.circuitBreaker(CouponAdapter.CIRCUIT_BREAKER).metrics.numberOfFailedCalls shouldBe 0
                executor.shutdown()
            }

            it("남은 자리는 coupon-discounts 이름의 bulkhead 지표로 보인다") {
                val meterRegistry = SimpleMeterRegistry()
                val bulkheadRegistry = BulkheadRegistry.of(
                    BulkheadConfig.ofDefaults(),
                    TaggedBulkheadMetricsPublisher(meterRegistry),
                )
                CouponAdapter(
                    couponClient = couponClient,
                    circuitBreakerRegistry = CircuitBreakerRegistry.ofDefaults(),
                    bulkheadRegistry = bulkheadRegistry,
                    couponDiscountProperties = CouponDiscountProperties(concurrency = 5),
                )

                fun gaugeValue(metric: String): Double {
                    return meterRegistry
                        .get(metric)
                        .tag("name", CouponAdapter.DISCOUNT_BULKHEAD)
                        .gauge()
                        .value()
                }
                gaugeValue("resilience4j.bulkhead.max.allowed.concurrent.calls") shouldBe 5.0
                gaugeValue("resilience4j.bulkhead.available.concurrent.calls") shouldBe 5.0
            }
        }
    })
