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
import java.time.Instant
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

    private fun reservedUsage(userCouponId: Long): String {
        val response = reserve(userCouponId)
        response.status shouldBe 200
        return response.map["usageId"] as String
    }

    private fun confirm(usageId: String, discountAmount: Long = 3_000, sequence: Int = 2): HttpResult {
        return coupon.post(
            path = "/internal/v1/usages/$usageId/confirm",
            body = mapOf("discountAmount" to discountAmount, "seq" to sequence),
        )
    }

    private fun release(usageId: String): HttpResult {
        return coupon.post(
            path = "/internal/v1/usages/$usageId/release",
            body = mapOf("reason" to "PAYMENT_FAILED", "seq" to 3),
        )
    }

    private fun restore(usageId: String, fault: String, cancelCompletedAt: Instant = TestClock.instant()): HttpResult {
        return coupon.post(
            path = "/internal/v1/usages/$usageId/restore",
            body = mapOf("cancelCompletedAt" to cancelCompletedAt.toString(), "fault" to fault, "seq" to 3),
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
        DriverManager.getConnection(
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
    fun `해제가 먼저 도착한 시도의 늦은 예약은 묘비 때문에 409 USAGE_CLOSED로 거절한다`() {
        val userCouponId = issued(template(), 1)
        release("attempt-1_$userCouponId").map["tombstone"] shouldBe true

        val late = reserve(userCouponId)

        late.status shouldBe 409
        late.map["code"] shouldBe "USAGE_CLOSED"
        couponStatus(userCouponId) shouldBe "ISSUED"
    }

    @Test
    fun `확정은 순번이 틀리면 400 BAD_SEQ, 없는 사용 건이면 404 USAGE_NOT_FOUND로 거절한다`() {
        val usageId = reservedUsage(issued(template(), 1))

        val badSequence = confirm(usageId, sequence = 3)
        val missing = confirm("attempt-9_9")

        badSequence.status shouldBe 400
        badSequence.map["code"] shouldBe "BAD_SEQ"
        missing.status shouldBe 404
        missing.map["code"] shouldBe "USAGE_NOT_FOUND"
    }

    @Test
    fun `예약과 다른 할인액의 확정은 422 AMOUNT_MISMATCH로 거절하고 쿠폰을 쓰지 않는다`() {
        val userCouponId = issued(template(), 1)
        val usageId = reservedUsage(userCouponId)

        val response = confirm(usageId, discountAmount = 2_999)

        response.status shouldBe 422
        response.map["code"] shouldBe "AMOUNT_MISMATCH"
        (response.map["reservedDiscount"] as Number).toLong() shouldBe 3_000L
        usageStatus(usageId) shouldBe "CONFIRM_REJECTED"
        couponStatus(userCouponId) shouldBe "RESERVED"
    }

    @Test
    fun `해제하면 쿠폰을 다시 쓸 수 있게 풀고 같은 해제를 다시 보내면 저장된 응답을 준다`() {
        val userCouponId = issued(template(), 1)
        val usageId = reservedUsage(userCouponId)

        val first = release(usageId)
        val again = release(usageId)

        first.status shouldBe 200
        first.map["result"] shouldBe "RELEASED"
        again.status shouldBe 200
        again.map["replayed"] shouldBe true
        couponStatus(userCouponId) shouldBe "ISSUED"
        usageStatus(usageId) shouldBe "RELEASED"
    }

    @Test
    fun `이미 확정된 사용 건의 해제는 409 ALREADY_CONFIRMED로 거절한다`() {
        val userCouponId = issued(template(), 1)
        val usageId = reservedUsage(userCouponId)
        confirm(usageId).status shouldBe 200

        val response = release(usageId)

        response.status shouldBe 409
        response.map["code"] shouldBe "ALREADY_CONFIRMED"
        couponStatus(userCouponId) shouldBe "USED"
    }

    @Test
    fun `복원이 확정보다 먼저 오면 425 CONFIRM_PENDING을 주고 확정 뒤 다시 받으면 쿠폰을 되돌린다`() {
        val userCouponId = issued(template(), 1)
        val usageId = reservedUsage(userCouponId)

        val early = restore(usageId, fault = "CUSTOMER")

        early.status shouldBe 425
        early.map["code"] shouldBe "CONFIRM_PENDING"
        couponStatus(userCouponId) shouldBe "RESERVED"

        confirm(usageId).status shouldBe 200
        val restored = restore(usageId, fault = "CUSTOMER")

        restored.status shouldBe 200
        restored.map["result"] shouldBe "RESTORED"
        couponStatus(userCouponId) shouldBe "ISSUED"
        usageStatus(usageId) shouldBe "RESTORED"
    }

    @Test
    fun `쿠폰이 이미 만료됐으면 고객 책임 취소는 되돌리지 않고 NOT_RESTORED를 준다`() {
        val userCouponId = issued(template(validDays = 1), 1)
        val usageId = reservedUsage(userCouponId)
        confirm(usageId).status shouldBe 200

        val response = restore(
            usageId = usageId,
            fault = "CUSTOMER",
            cancelCompletedAt = TestClock.instant().plus(Duration.ofDays(2)),
        )

        response.status shouldBe 200
        response.map["result"] shouldBe "NOT_RESTORED"
        usageStatus(usageId) shouldBe "NOT_RESTORED"
        couponStatus(userCouponId) shouldBe "USED"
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

    @Test
    fun `같은 복원을 다시 받으면 보상 쿠폰을 새로 만들지 않고 같은 쿠폰으로 답한다`() {
        val userCouponId = issued(template(validDays = 1), 1)
        val usageId = reservedUsage(userCouponId)
        confirm(usageId).status shouldBe 200
        val cancelCompletedAt = TestClock.instant().plus(Duration.ofDays(2))

        val first = restore(usageId = usageId, fault = "SELLER", cancelCompletedAt = cancelCompletedAt)
        val again = restore(usageId = usageId, fault = "SELLER", cancelCompletedAt = cancelCompletedAt)

        first.map["result"] shouldBe "COMPENSATED"
        again.map["replayed"] shouldBe true
        again.map["compensationCouponId"] shouldBe first.map["compensationCouponId"]
        couponDatabase
            .sql("SELECT COUNT(*) FROM user_coupons WHERE source = 'COMPENSATION'")
            .query(Int::class.java)
            .single() shouldBe 1
    }
}
