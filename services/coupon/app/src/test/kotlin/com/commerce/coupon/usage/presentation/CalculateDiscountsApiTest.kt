package com.commerce.coupon.usage.presentation

import com.commerce.coupon.CouponIntegrationTest
import com.commerce.support.Contracts
import com.commerce.support.TestClock
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.time.Duration

class CalculateDiscountsApiTest : CouponIntegrationTest() {
    private fun calculate(userId: Long = 1, orderAmount: Long = 20_000): List<Map<*, *>> {
        val response = coupon.get("/internal/v1/coupons/discounts?userId=$userId&orderAmount=$orderAmount")
        response.status shouldBe 200
        return response.map["coupons"] as List<Map<*, *>>
    }

    private fun userCouponIds(coupons: List<Map<*, *>>): List<Long> {
        return coupons.map { coupon -> (coupon["userCouponId"] as Number).toLong() }
    }

    @Test
    fun `요청과 응답은 coupon-internal-discounts v1 fixture와 같은 모양이다`() {
        val objectMapper = jacksonObjectMapper()
        val request = objectMapper.readValue(
            Contracts.fixture("coupon-internal-discounts/v1/calculate-request.json"),
            Map::class.java,
        )
        val userId = (request["userId"] as Number).toLong()
        issued(template(name = "10% 할인", type = "RATE", value = 10, maxDiscount = 5_000), userId)
        issued(template(name = "3천원 할인"), userId)

        val response = coupon.get(
            "/internal/v1/coupons/discounts?userId=$userId&orderAmount=${request["orderAmount"]}",
        )

        response.status shouldBe 200
        response.body shouldBe
            objectMapper.readValue(
                Contracts.fixture("coupon-internal-discounts/v1/calculate-response.json"),
                Map::class.java,
            )
    }

    @Test
    fun `정률 쿠폰은 최대 할인 금액까지만 계산하고 할인액이 큰 쿠폰부터 준다`() {
        val rate = issued(template(type = "RATE", value = 10, maxDiscount = 5_000), 1)
        val fixed = issued(template(value = 7_000), 1)

        val coupons = calculate(orderAmount = 100_000)

        userCouponIds(coupons) shouldBe listOf(fixed, rate)
        coupons.map { coupon -> (coupon["discountAmount"] as Number).toLong() } shouldBe listOf(7_000L, 5_000L)
    }

    @Test
    fun `최소 주문 금액에 못 미치는 쿠폰은 목록에 없다`() {
        val reachable = issued(template(min = 10_000), 1)
        issued(template(min = 50_000), 1)

        userCouponIds(calculate(orderAmount = 20_000)) shouldBe listOf(reachable)
    }

    @Test
    fun `예약 중인 쿠폰과 만료된 쿠폰과 남의 쿠폰은 목록에 없다`() {
        val usable = issued(template(), 1)
        val reserved = issued(template(), 1)
        issued(template(), 2)
        val expiring = issued(template(validDays = 1), 1)
        reserveFor(reserved)
        TestClock.advance(Duration.ofDays(2))
        val laterUsable = issued(template(), 1)

        couponStatus(expiring) shouldBe "EXPIRED"
        userCouponIds(calculate()) shouldBe listOf(usable, laterUsable)
    }

    @Test
    fun `계산은 쿠폰도 사용 건도 바꾸지 않는다`() {
        val userCouponId = issued(template(), 1)

        calculate()

        couponStatus(userCouponId) shouldBe "ISSUED"
        couponDatabase.sql("SELECT COUNT(*) FROM coupon_usages").query(Int::class.java).single() shouldBe 0
    }

    @Test
    fun `계산한 할인액은 같은 금액으로 예약했을 때의 할인액과 같다`() {
        val userCouponId = issued(template(type = "RATE", value = 15, maxDiscount = 4_000), 1)

        val calculated = (calculate(orderAmount = 23_333).single()["discountAmount"] as Number).toLong()
        val reserved = coupon.post(
            path = "/internal/v1/coupons/$userCouponId/reserve",
            body = mapOf(
                "orderId" to 1,
                "paymentAttemptId" to "attempt-1",
                "userId" to 1,
                "finalOrderAmount" to 23_333,
            ),
        )

        reserved.status shouldBe 200
        (reserved.map["discountAmount"] as Number).toLong() shouldBe calculated
    }

    @Test
    fun `서비스 토큰이 없으면 401이고 값이 틀리면 400이다`() {
        couponApi.get("/internal/v1/coupons/discounts?userId=1&orderAmount=20000").status shouldBe 401
        coupon.get("/internal/v1/coupons/discounts?userId=0&orderAmount=20000").status shouldBe 400
        coupon.get("/internal/v1/coupons/discounts?userId=1&orderAmount=0").status shouldBe 400
        coupon.get("/internal/v1/coupons/discounts?userId=1").status shouldBe 400
    }

    private fun reserveFor(userCouponId: Long) {
        coupon
            .post(
                path = "/internal/v1/coupons/$userCouponId/reserve",
                body = mapOf(
                    "orderId" to 9,
                    "paymentAttemptId" to "attempt-9",
                    "userId" to 1,
                    "finalOrderAmount" to 20_000,
                ),
            ).status shouldBe 200
    }
}
