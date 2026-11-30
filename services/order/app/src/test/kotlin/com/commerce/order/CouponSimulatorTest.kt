package com.commerce.order

import com.commerce.order.outbox.domain.ReserveResult
import com.commerce.order.outbox.infra.coupon.CouponAdapter
import com.commerce.order.outbox.infra.coupon.RestCouponClient
import com.commerce.support.Contracts
import com.commerce.support.InternalService
import com.commerce.support.TestClock
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import tools.jackson.databind.JsonNode
import tools.jackson.databind.node.ObjectNode
import tools.jackson.module.kotlin.jacksonObjectMapper

class CouponSimulatorTest {
    private val objectMapper = jacksonObjectMapper()

    @BeforeEach
    fun reset() {
        TestClock.reset()
        CouponSimulator.reset()
    }

    @Test
    fun `예약 응답은 coupon-internal-usages v1 fixture와 같은 JSON이다`() {
        val reply = reserveFixtureCoupon()

        reply.httpStatus shouldBe 200
        objectMapper.readTree(CouponSimulator.restBodyOf(reply)) shouldBe fixture(RESPONSE_FIXTURE)
    }

    @Test
    fun `최소 주문 금액 거절은 fixture와 같은 JSON과 422다`() {
        issueFixtureCoupon(minOrderAmount = 50_000)

        val reply = CouponSimulator.reserve(FIXTURE_USER_COUPON_ID, fixture(REQUEST_FIXTURE))

        reply.httpStatus shouldBe 422
        objectMapper.readTree(CouponSimulator.restBodyOf(reply)) shouldBe
            fixture("coupon-internal-usages/v1/reserve-response-min-order-amount-not-met.json")
    }

    @Test
    fun `order의 쿠폰 어댑터는 시뮬레이터 응답에서 fixture의 사용 건과 할인액을 읽는다`() {
        issueFixtureCoupon()
        val adapter = CouponAdapter(
            couponClient = RestCouponClient(
                baseUrl = CouponSimulator.url,
                internalServiceToken = InternalService.TOKEN,
            ),
            circuitBreakerRegistry = CircuitBreakerRegistry.ofDefaults(),
        )

        val reserved = adapter.reserve(
            userCouponId = FIXTURE_USER_COUPON_ID,
            orderId = FIXTURE_ORDER_ID,
            attemptId = FIXTURE_ATTEMPT_ID,
            userId = FIXTURE_USER_ID,
            finalOrderAmount = FIXTURE_AMOUNT,
        )

        reserved shouldBe ReserveResult.Reserved(usageId = FIXTURE_USAGE_ID, discountAmount = 3_000)
    }

    @Test
    fun `같은 예약을 다시 받으면 replayed를 달고 본문이 다르면 IDEMPOTENCY_MISMATCH다`() {
        val request = fixture(REQUEST_FIXTURE)
        reserveFixtureCoupon()
        val again = CouponSimulator.reserve(FIXTURE_USER_COUPON_ID, request)
        val changed = (request.deepCopy() as ObjectNode).put("finalOrderAmount", 30_000)

        again.replayed shouldBe true
        CouponSimulator.reserve(FIXTURE_USER_COUPON_ID, changed).outcome shouldBe "IDEMPOTENCY_MISMATCH"
    }

    @Test
    fun `만료 모드의 쿠폰은 예약을 COUPON_EXPIRED로 거절한다`() {
        issueFixtureCoupon()
        CouponSimulator.expire(FIXTURE_USER_COUPON_ID)

        val reply = CouponSimulator.reserve(FIXTURE_USER_COUPON_ID, fixture(REQUEST_FIXTURE))

        reply.outcome shouldBe "COUPON_EXPIRED"
        reply.httpStatus shouldBe 422
        CouponSimulator.couponStatus(FIXTURE_USER_COUPON_ID) shouldBe "EXPIRED"
    }

    @Test
    fun `거절 모드는 쿠폰 규칙과 상관없이 지정한 결과로 예약을 거절한다`() {
        issueFixtureCoupon()
        CouponSimulator.refuseReserves("COUPON_HELD")

        val reply = CouponSimulator.reserve(FIXTURE_USER_COUPON_ID, fixture(REQUEST_FIXTURE))

        reply.outcome shouldBe "COUPON_HELD"
        reply.httpStatus shouldBe 409
        CouponSimulator.couponStatus(FIXTURE_USER_COUPON_ID) shouldBe "ISSUED"
    }

    @Test
    fun `확정 결과는 CONFIRM-CONFIRMED fixture와 같은 JSON이다`() {
        reserveFixtureCoupon()

        resultOf("CONFIRM.json") shouldBe fixture("coupon-usage-results/v1/CONFIRM-CONFIRMED.json")
    }

    @Test
    fun `예약과 다른 할인액의 확정 결과는 CONFIRM-AMOUNT_MISMATCH fixture와 같은 JSON이다`() {
        reserveFixtureCoupon()
        val command = commandFixture("CONFIRM.json")
        (command.get("data") as ObjectNode).put("discountAmount", 2_999)

        resultOf(command) shouldBe fixture("coupon-usage-results/v1/CONFIRM-AMOUNT_MISMATCH.json")
    }

    @Test
    fun `해제 결과는 RELEASE-RELEASED fixture와 같은 JSON이다`() {
        reserveFixtureCoupon()

        resultOf("RELEASE.json") shouldBe fixture("coupon-usage-results/v1/RELEASE-RELEASED.json")
    }

    @Test
    fun `확정된 사용 건의 복원 결과는 RESTORE-RESTORED fixture와 같은 JSON이다`() {
        reserveFixtureCoupon()
        resultOf("CONFIRM.json")

        resultOf("RESTORE.json") shouldBe fixture("coupon-usage-results/v1/RESTORE-RESTORED.json")
    }

    @Test
    fun `확정보다 먼저 온 복원 결과는 RESTORE-CONFIRM_PENDING fixture와 같은 JSON이다`() {
        reserveFixtureCoupon()

        resultOf("RESTORE.json") shouldBe fixture("coupon-usage-results/v1/RESTORE-CONFIRM_PENDING.json")
    }

    @Test
    fun `만료 뒤 판매자 귀책 복원 결과는 RESTORE-COMPENSATED fixture와 같은 모양이다`() {
        reserveFixtureCoupon()
        resultOf("CONFIRM.json")

        val result = resultOf("RESTORE-SELLER.json") as ObjectNode

        result.get("compensationCouponId").asLong() shouldBe FIXTURE_USER_COUPON_ID + 1
        result.put("compensationCouponId", FIXTURE_COMPENSATION_COUPON_ID)
        result shouldBe fixture("coupon-usage-results/v1/RESTORE-COMPENSATED.json")
    }

    private fun fixture(path: String): JsonNode {
        return objectMapper.readTree(Contracts.fixture(path))
    }

    private fun commandFixture(name: String): JsonNode {
        return fixture("coupon-usage-commands/v1/$name")
    }

    private fun resultOf(name: String): JsonNode {
        return resultOf(commandFixture(name))
    }

    private fun resultOf(command: JsonNode): JsonNode {
        val reply = CouponSimulator.handle(command)
        return objectMapper.readTree(CouponSimulator.resultOf(command, reply))
    }

    private fun reserveFixtureCoupon(): CouponSimulator.Reply {
        issueFixtureCoupon()
        return CouponSimulator.reserve(FIXTURE_USER_COUPON_ID, fixture(REQUEST_FIXTURE))
    }

    // 왜: fixture의 usageId가 9번 쿠폰을 가리키므로 앞 여덟 장을 다른 사용자에게 먼저 발급해 번호를 맞춤
    private fun issueFixtureCoupon(minOrderAmount: Long = 10_000) {
        val templateId = CouponSimulator.template(minOrderAmount = minOrderAmount)
        repeat(FIXTURE_USER_COUPON_ID.toInt() - 1) { CouponSimulator.issue(templateId = templateId, userId = 1) }
        CouponSimulator.issue(templateId = templateId, userId = FIXTURE_USER_ID)
    }

    companion object {
        private const val REQUEST_FIXTURE = "coupon-internal-usages/v1/reserve-request.json"
        private const val RESPONSE_FIXTURE = "coupon-internal-usages/v1/reserve-response.json"
        private const val FIXTURE_USER_COUPON_ID = 9L
        private const val FIXTURE_USER_ID = 7L
        private const val FIXTURE_ORDER_ID = 55L
        private const val FIXTURE_AMOUNT = 20_000L
        private const val FIXTURE_ATTEMPT_ID = "c4b1e1b0-7c53-4a3a-8d0e-0f6f4a5b2c11"
        private const val FIXTURE_USAGE_ID = "${FIXTURE_ATTEMPT_ID}_$FIXTURE_USER_COUPON_ID"
        private const val FIXTURE_COMPENSATION_COUPON_ID = 42
    }
}
