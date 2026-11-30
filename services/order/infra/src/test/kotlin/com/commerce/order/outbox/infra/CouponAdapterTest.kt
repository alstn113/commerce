package com.commerce.order.outbox.infra

import com.commerce.order.outbox.domain.ApplicableCoupon
import com.commerce.order.outbox.domain.DiscountCalculation
import com.commerce.order.outbox.domain.ReserveResult
import com.commerce.order.outbox.infra.coupon.CouponAdapter
import com.commerce.order.outbox.infra.coupon.CouponClient
import com.commerce.order.outbox.infra.coupon.CouponUnavailableException
import com.commerce.order.outbox.infra.coupon.dto.CouponDiscountsResponse
import com.commerce.order.outbox.infra.coupon.dto.CouponUsageResponse
import io.github.resilience4j.circuitbreaker.CircuitBreaker
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.springframework.http.ResponseEntity
import java.time.Instant

class CouponAdapterTest :
    DescribeSpec({
        val couponClient = mockk<CouponClient>()
        val httpCouponAdapter = CouponAdapter(
            couponClient = couponClient,
            circuitBreakerRegistry = CircuitBreakerRegistry.ofDefaults(),
        )

        fun respond(status: Int, body: CouponUsageResponse) {
            every { couponClient.post(any(), any()) } returns ResponseEntity.status(status).body(body)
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
                every { couponClient.post(any(), any()) } throws CouponUnavailableException()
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

            it("200은 계산된 쿠폰 목록이고 사용자와 금액을 질의로 보낸다") {
                every {
                    couponClient.getDiscounts("/internal/v1/coupons/discounts?userId=7&orderAmount=20000")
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
                every { couponClient.getDiscounts(any()) } returns
                    ResponseEntity.status(400).body(CouponDiscountsResponse())
                httpCouponAdapter.calculate(userId = 7, orderAmount = 20_000) shouldBe DiscountCalculation.Unavailable
                every { couponClient.getDiscounts(any()) } returns
                    ResponseEntity.status(503).body(CouponDiscountsResponse())
                httpCouponAdapter.calculate(userId = 7, orderAmount = 20_000) shouldBe DiscountCalculation.Unavailable
                every { couponClient.getDiscounts(any()) } throws CouponUnavailableException()
                httpCouponAdapter.calculate(userId = 7, orderAmount = 20_000) shouldBe DiscountCalculation.Unavailable
            }

            it("서킷이 열려 있으면 보내지 않고 계산할 수 없음으로 본다") {
                val registry = CircuitBreakerRegistry.ofDefaults()
                registry.circuitBreaker(CouponAdapter.CIRCUIT_BREAKER).transitionToOpenState()
                val openAdapter = CouponAdapter(couponClient = couponClient, circuitBreakerRegistry = registry)
                every { couponClient.getDiscounts(any()) } returns ResponseEntity.ok(body)

                openAdapter.calculate(userId = 7, orderAmount = 20_000) shouldBe DiscountCalculation.Unavailable
                registry.circuitBreaker(CouponAdapter.CIRCUIT_BREAKER).state shouldBe CircuitBreaker.State.OPEN
            }
        }
    })
