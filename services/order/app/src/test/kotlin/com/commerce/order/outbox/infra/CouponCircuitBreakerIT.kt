package com.commerce.order.outbox.infra

import com.commerce.order.FaultyCouponClient.Mode
import com.commerce.order.FaultyCouponClient.Operation
import com.commerce.order.OrderIntegrationTest
import com.commerce.order.payment.application.dto.PayResult
import com.commerce.order.payment.application.dto.PreparePaymentCommand
import com.commerce.support.TestClock
import io.github.resilience4j.circuitbreaker.CircuitBreaker
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Duration

class CouponCircuitBreakerIT : OrderIntegrationTest() {
    private val couponCircuitBreaker: CircuitBreaker
        get() {
            return circuitBreakerRegistry.circuitBreaker("coupon")
        }

    @Test
    fun `예약 실패가 쌓이면 회로가 열려 쿠폰 서비스를 부르지 않고 503으로 돌리고 반열림에서 성공하면 닫힌다`() {
        val failingOrders = (1..FAILURES_TO_OPEN).map { index -> orderFor(index.toLong()) }
        couponCircuitBreaker.reset()
        failingOrders.forEachIndexed { index, orderId ->
            faultyCouponClient.fail(operation = Operation.RESERVE, mode = Mode.FAIL_BEFORE)
            prepareWithCoupon(orderId = orderId, userId = index + 1L).code shouldBe "COUPON_UNAVAILABLE"
        }
        couponCircuitBreaker.state shouldBe CircuitBreaker.State.OPEN

        val userCouponId = issued(
            templateId = template(),
            userId = BLOCKED_USER,
        )
        prepareWithCoupon(
            orderId = orderFor(BLOCKED_USER),
            userId = BLOCKED_USER,
            userCouponId = userCouponId,
        ).code shouldBe "COUPON_UNAVAILABLE"
        couponStatus(userCouponId) shouldBe "ISSUED"

        val halfOpenOrders = (1..HALF_OPEN_CALLS).map { index -> orderFor(BLOCKED_USER + index) }
        couponCircuitBreaker.transitionToHalfOpenState()
        halfOpenOrders.forEachIndexed { index, orderId ->
            prepareWithCoupon(orderId = orderId, userId = BLOCKED_USER + 1 + index).code shouldBe "READY"
        }
        couponCircuitBreaker.state shouldBe CircuitBreaker.State.CLOSED
        prepareWithCoupon(
            orderId = orderFor(BLOCKED_USER),
            userId = BLOCKED_USER,
            userCouponId = userCouponId,
        ).code shouldBe "READY"
        couponStatus(userCouponId) shouldBe "RESERVED"
    }

    @Test
    fun `회로가 막은 예약은 해제 명령 없이 시도를 닫아 회복 직후 같은 주문을 다시 준비할 수 있다`() {
        couponCircuitBreaker.transitionToOpenState()
        val userCouponId = issued(
            templateId = template(),
            userId = BLOCKED_USER,
        )
        val orderId = orderOf(BLOCKED_USER, product(20_000) to 1)
        val command = PreparePaymentCommand(
            orderId = orderId,
            userId = BLOCKED_USER,
            userCouponId = userCouponId,
        )

        preparePaymentService(command).code shouldBe "COUPON_UNAVAILABLE"
        outboxRows() shouldBe emptyList()
        attempts(orderId).single().status shouldBe "CLOSED"

        couponCircuitBreaker.transitionToClosedState()
        preparePaymentService(command).code shouldBe "READY"
        couponStatus(userCouponId) shouldBe "RESERVED"
    }

    @Test
    fun `회로가 열려 있어도 확정과 해제 명령은 Kafka로 나가 쿠폰에 반영된다`() {
        val confirmedCouponId = issued(
            templateId = template(),
            userId = BLOCKED_USER,
        )
        val confirmedOrderId = orderOf(BLOCKED_USER, product(20_000) to 1)
        pay(
            orderId = confirmedOrderId,
            userId = BLOCKED_USER,
            userCouponId = confirmedCouponId,
        ).code shouldBe "PAID"
        val releasedCouponId = issued(
            templateId = template(),
            userId = BLOCKED_USER + 1,
        )
        prepareWithCoupon(
            orderId = orderFor(BLOCKED_USER + 1),
            userId = BLOCKED_USER + 1,
            userCouponId = releasedCouponId,
        ).code shouldBe "READY"
        TestClock.advance(Duration.ofMinutes(16))
        expireUnpaidOrdersService()

        couponCircuitBreaker.transitionToOpenState()
        relayAll()

        couponCircuitBreaker.state shouldBe CircuitBreaker.State.OPEN
        outboxRows().map { row -> row.second } shouldBe listOf("DONE", "DONE")
        couponStatus(confirmedCouponId) shouldBe "USED"
        orderStatus(confirmedOrderId) shouldBe "PAID"
        couponStatus(releasedCouponId) shouldBe "ISSUED"
        attemptStatuses() shouldContainExactlyInAnyOrder listOf("APPROVED", "CLOSED")
    }

    @Test
    fun `쿠폰 서비스의 업무 거절은 성공으로 세어 회로를 열지 않는다`() {
        val templateId = template(min = 50_000)
        repeat(FAILURES_TO_OPEN) { index ->
            val userId = index + 1L
            prepareWithCoupon(
                orderId = orderFor(userId),
                userId = userId,
                userCouponId = issued(
                    templateId = templateId,
                    userId = userId,
                ),
            ).code shouldBe "MIN_ORDER_AMOUNT_NOT_MET"
        }
        couponCircuitBreaker.state shouldBe CircuitBreaker.State.CLOSED
        couponCircuitBreaker.metrics.numberOfFailedCalls shouldBe 0
    }

    private fun orderFor(userId: Long): Long {
        return orderOf(userId, product(20_000) to 1)
    }

    private fun prepareWithCoupon(
        orderId: Long,
        userId: Long,
        userCouponId: Long = issued(
            templateId = template(),
            userId = userId,
        ),
    ): PayResult {
        return preparePaymentService(
            PreparePaymentCommand(
                orderId = orderId,
                userId = userId,
                userCouponId = userCouponId,
            ),
        )
    }

    private fun attemptStatuses(): List<String> {
        return orderDatabase
            .sql("SELECT status FROM payment_attempts WHERE user_coupon_id IS NOT NULL ORDER BY created_at")
            .query { resultSet, _ -> resultSet.getString(1) }
            .list()
    }

    companion object {
        const val FAILURES_TO_OPEN = 5
        const val HALF_OPEN_CALLS = 3
        const val BLOCKED_USER = 100L
    }
}
