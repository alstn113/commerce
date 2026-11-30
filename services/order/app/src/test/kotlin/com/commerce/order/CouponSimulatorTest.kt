package com.commerce.order

import com.commerce.order.outbox.domain.ApplicableCoupon
import com.commerce.order.outbox.domain.DiscountCalculation
import com.commerce.order.outbox.domain.ReserveResult
import com.commerce.order.outbox.infra.coupon.CouponAdapter
import com.commerce.order.outbox.infra.coupon.RestCouponClient
import com.commerce.order.outbox.infra.coupon.config.CouponDiscountProperties
import com.commerce.support.Contracts
import com.commerce.support.InternalService
import com.commerce.support.TestClock
import io.github.resilience4j.bulkhead.BulkheadRegistry
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import tools.jackson.databind.JsonNode
import tools.jackson.databind.node.ObjectNode
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.time.Instant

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
    fun `할인 계산 응답은 coupon-internal-discounts v1 fixture와 같은 JSON이다`() {
        val request = fixture("coupon-internal-discounts/v1/calculate-request.json")
        val userId = request["userId"].asLong()
        CouponSimulator.issue(
            templateId = CouponSimulator.template(name = "10% 할인", type = "RATE", value = 10, maxDiscount = 5_000),
            userId = userId,
        )
        CouponSimulator.issue(templateId = CouponSimulator.template(name = "3천원 할인"), userId = userId)

        val body = CouponSimulator.calculate(userId = userId, orderAmount = request["orderAmount"].asLong())

        objectMapper.readTree(body) shouldBe fixture("coupon-internal-discounts/v1/calculate-response.json")
    }

    @Test
    fun `할인 계산은 최소 금액 미달·만료·남의 쿠폰을 빼고 쿠폰을 바꾸지 않는다`() {
        val reachable = CouponSimulator.issue(templateId = CouponSimulator.template(), userId = 1)
        CouponSimulator.issue(templateId = CouponSimulator.template(minOrderAmount = 50_000), userId = 1)
        CouponSimulator.issue(templateId = CouponSimulator.template(), userId = 2)
        val expired = CouponSimulator.issue(templateId = CouponSimulator.template(), userId = 1)
        CouponSimulator.expire(expired)

        val coupons = objectMapper.readTree(CouponSimulator.calculate(userId = 1, orderAmount = 20_000))["coupons"]

        coupons.values().map { coupon -> coupon["userCouponId"].asLong() } shouldBe listOf(reachable)
        CouponSimulator.couponStatus(reachable) shouldBe "ISSUED"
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
            bulkheadRegistry = BulkheadRegistry.ofDefaults(),
            couponDiscountProperties = CouponDiscountProperties(),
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
    fun `order의 쿠폰 어댑터는 시뮬레이터의 할인 계산 응답에서 fixture의 쿠폰과 할인액을 읽는다`() {
        val request = fixture("coupon-internal-discounts/v1/calculate-request.json")
        val userId = request["userId"].asLong()
        CouponSimulator.issue(
            templateId = CouponSimulator.template(name = "10% 할인", type = "RATE", value = 10, maxDiscount = 5_000),
            userId = userId,
        )
        CouponSimulator.issue(templateId = CouponSimulator.template(name = "3천원 할인"), userId = userId)
        val adapter = CouponAdapter(
            couponClient = RestCouponClient(
                baseUrl = CouponSimulator.url,
                internalServiceToken = InternalService.TOKEN,
            ),
            circuitBreakerRegistry = CircuitBreakerRegistry.ofDefaults(),
            bulkheadRegistry = BulkheadRegistry.ofDefaults(),
            couponDiscountProperties = CouponDiscountProperties(),
        )

        val calculated = adapter.calculate(userId = userId, orderAmount = request["orderAmount"].asLong())

        calculated shouldBe DiscountCalculation.Calculated(
            fixture("coupon-internal-discounts/v1/calculate-response.json")["coupons"].values().map { coupon ->
                ApplicableCoupon(
                    userCouponId = coupon["userCouponId"].asLong(),
                    name = coupon["name"].asString(),
                    discountType = coupon["discountType"].asString(),
                    discountValue = coupon["discountValue"].asLong(),
                    maxDiscount = coupon["maxDiscount"].let { node -> if (node.isNull) null else node.asLong() },
                    minOrderAmount = coupon["minOrderAmount"].asLong(),
                    expiresAt = Instant.parse(coupon["expiresAt"].asString()),
                    discountAmount = coupon["discountAmount"].asLong(),
                )
            },
        )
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

    @ParameterizedTest(name = "{0}")
    @MethodSource("sharedScenarios")
    fun `실제 쿠폰 시험과 같은 시나리오 파일을 시뮬레이터도 같은 결과 fixture로 답한다`(name: String, steps: JsonNode) {
        reserveFixtureCoupon()

        steps.forEach { step ->
            val command = commandFixture("${step["command"].asString()}.json")
            step["discountAmount"]?.let { amount ->
                (command.get("data") as ObjectNode).put("discountAmount", amount.asLong())
            }

            resultOf(command) shouldBe fixture("coupon-usage-results/v1/${step["result"].asString()}.json")
        }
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
        @JvmStatic
        fun sharedScenarios(): List<Arguments> {
            val scenarios = jacksonObjectMapper().readTree(
                Contracts.fixture("coupon-usage-scenarios/v1/scenarios.json"),
            )
            return scenarios.values().map { scenario -> Arguments.of(scenario["name"].asString(), scenario["steps"]) }
        }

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
