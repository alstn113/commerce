package com.commerce.coupon.usage.presentation

import com.commerce.coupon.CouponIntegrationTest
import com.commerce.support.Containers
import com.commerce.support.Contracts
import com.commerce.support.HttpResult
import com.commerce.support.TestClock
import com.commerce.support.concurrently
import com.commerce.support.eventually
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.ints.shouldBeGreaterThan
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.sql.DriverManager
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

class UsageControllerApiTest : CouponIntegrationTest() {
    private fun reserve(
        userCouponId: Long,
        orderId: Long = 1,
        userId: Long = 1,
        amount: Long = 20_000,
    ): HttpResult {
        return coupon.post(
            path = "/internal/v1/coupons/$userCouponId/reserve",
            body = mapOf(
                "orderId" to orderId,
                "paymentAttemptId" to "attempt-$orderId",
                "userId" to userId,
                "finalOrderAmount" to amount,
            ),
        )
    }

    @Test
    fun `최소 주문 금액에 못 미치면 422 MIN_ORDER_AMOUNT_NOT_MET을 주고 쿠폰도 사용 건도 그대로 둔다`() {
        val userCouponId = issued(template(min = 10_000), 1)

        val response = reserve(userCouponId, amount = 9_000)

        response.status shouldBe 422
        response.map["code"] shouldBe "MIN_ORDER_AMOUNT_NOT_MET"
        couponStatus(userCouponId) shouldBe "ISSUED"
        usageStatus("attempt-1_$userCouponId") shouldBe null
    }

    @Test
    fun `정률 쿠폰은 최대 할인 금액까지만 할인한다`() {
        val userCouponId = issued(template(type = "RATE", value = 10, maxDiscount = 5_000), 1)

        val response = reserve(userCouponId, amount = 100_000)

        response.status shouldBe 200
        (response.map["discountAmount"] as Number).toLong() shouldBe 5_000L
        couponStatus(userCouponId) shouldBe "RESERVED"
    }

    @Test
    fun `만료된 쿠폰은 422 COUPON_EXPIRED로 거절한다`() {
        val userCouponId = issued(template(validDays = 1), 1)
        TestClock.advance(Duration.ofDays(2))

        val response = reserve(userCouponId)

        response.status shouldBe 422
        response.map["code"] shouldBe "COUPON_EXPIRED"
    }

    @Test
    fun `남의 쿠폰은 404 COUPON_NOT_FOUND로 거절하고 쿠폰을 바꾸지 않는다`() {
        val userCouponId = issued(template(), 1)

        val response = reserve(userCouponId, userId = 2)

        response.status shouldBe 404
        response.map["code"] shouldBe "COUPON_NOT_FOUND"
        couponStatus(userCouponId) shouldBe "ISSUED"
    }

    @Test
    fun `같은 쿠폰을 두 결제 시도가 동시에 예약하면 하나만 성공하고 다른 쪽은 409 COUPON_HELD다`() {
        val userCouponId = issued(template(), 1)

        val codes = concurrently(2) { index ->
            val response = reserve(userCouponId, orderId = 100L + index)
            if (response.status == 200) {
                "OK"
            } else {
                response.map["code"]
            }
        }

        codes shouldContainExactlyInAnyOrder listOf("OK", "COUPON_HELD")
        couponStatus(userCouponId) shouldBe "RESERVED"
    }

    @Test
    fun `예약은 쿠폰 행 잠금 뒤에 실제로 줄을 서고 앞 예약이 커밋되면 COUPON_HELD로 거절된다`() {
        val userCouponId = issued(template(), 1)
        DriverManager
            .getConnection(
                Containers.mysql.jdbcUrl,
                Containers.mysql.username,
                Containers.mysql.password,
            ).use { holder ->
                holder.autoCommit = false
                holder
                    .createStatement()
                    .executeUpdate(
                        "UPDATE user_coupons SET status = 'RESERVED', holder_attempt_id = 'other' WHERE id = $userCouponId",
                    )

                val reserving = CompletableFuture.supplyAsync { reserve(userCouponId) }
                eventually(10_000) { lockWaiters("user_coupons") shouldBeGreaterThan 0 }
                reserving.isDone shouldBe false

                holder.commit()
                val response = reserving.get(10, TimeUnit.SECONDS)
                response.status shouldBe 409
                response.map["code"] shouldBe "COUPON_HELD"
            }
    }

    @Test
    fun `예약 요청과 응답은 coupon-internal-usages v1 fixture와 같은 모양이다`() {
        val objectMapper = jacksonObjectMapper()
        val request = objectMapper.readValue(
            Contracts.fixture("coupon-internal-usages/v1/reserve-request.json"),
            Map::class.java,
        )
        val userCouponId = issued(template(), (request["userId"] as Number).toLong())

        val reserved = coupon.post("/internal/v1/coupons/$userCouponId/reserve", request)

        reserved.status shouldBe 200
        reserved.body shouldBe
            objectMapper.readValue(
                Contracts.fixture("coupon-internal-usages/v1/reserve-response.json").replace("_9", "_$userCouponId"),
                Map::class.java,
            )
        val refusedCouponId = issued(template(min = 50_000), (request["userId"] as Number).toLong())
        val refused = coupon.post("/internal/v1/coupons/$refusedCouponId/reserve", request)
        refused.status shouldBe 422
        refused.body shouldBe
            objectMapper.readValue(
                Contracts.fixture("coupon-internal-usages/v1/reserve-response-min-order-amount-not-met.json"),
                Map::class.java,
            )
    }
}
