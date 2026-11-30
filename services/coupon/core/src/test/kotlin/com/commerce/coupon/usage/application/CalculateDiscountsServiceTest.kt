package com.commerce.coupon.usage.application

import com.commerce.coupon.common.application.UserCouponRepository
import com.commerce.coupon.common.application.dto.UsableCoupon
import com.commerce.coupon.common.domain.DiscountPolicy
import com.commerce.coupon.usage.application.dto.CalculateDiscountsQuery
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class CalculateDiscountsServiceTest :
    DescribeSpec({
        val now = Instant.parse("2026-11-26T03:00:00Z")
        val clock = Clock.fixed(now, ZoneOffset.UTC)

        fun couponOf(
            id: Long,
            type: String,
            value: Long,
            maxDiscount: Long? = null,
            minOrderAmount: Long = 0,
        ): UsableCoupon {
            return UsableCoupon(
                userCouponId = id,
                templateId = id,
                name = "쿠폰 $id",
                expiresAt = now.plusSeconds(60),
                discountPolicy = DiscountPolicy(
                    type = type,
                    value = value,
                    maxDiscount = maxDiscount,
                    minOrderAmount = minOrderAmount,
                ),
            )
        }

        fun serviceOf(vararg coupons: UsableCoupon): CalculateDiscountsService {
            val userCouponRepository = mockk<UserCouponRepository> {
                every { findUsable(userId = 7, now = now) } returns coupons.toList()
            }
            return CalculateDiscountsService(userCouponRepository = userCouponRepository, clock = clock)
        }

        describe("할인 계산") {
            it("예약과 같은 정책으로 할인액을 계산하고 큰 순서로 돌려주며 같으면 id 순이다") {
                val service = serviceOf(
                    couponOf(id = 1, type = "FIXED", value = 3_000),
                    couponOf(id = 2, type = "RATE", value = 10, maxDiscount = 2_000),
                    couponOf(id = 3, type = "FIXED", value = 3_000),
                )

                val results = service(CalculateDiscountsQuery(userId = 7, orderAmount = 50_000))

                results.map { result -> result.userCouponId to result.discountAmount } shouldBe
                    listOf(1L to 3_000L, 3L to 3_000L, 2L to 2_000L)
            }

            it("최소 주문 금액에 못 미치는 쿠폰은 뺀다") {
                val service = serviceOf(
                    couponOf(id = 1, type = "FIXED", value = 3_000, minOrderAmount = 30_000),
                    couponOf(id = 2, type = "FIXED", value = 1_000, minOrderAmount = 10_000),
                )

                val results = service(CalculateDiscountsQuery(userId = 7, orderAmount = 20_000))

                results.map { result -> result.userCouponId } shouldBe listOf(2L)
            }

            it("할인액은 주문 금액을 넘지 않는다") {
                val service = serviceOf(couponOf(id = 1, type = "FIXED", value = 9_000))

                val results = service(CalculateDiscountsQuery(userId = 7, orderAmount = 4_000))

                results.single().discountAmount shouldBe 4_000
            }
        }
    })
