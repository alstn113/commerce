package commerce.order.outbox.infra

import commerce.order.payment.application.dto.PayResult
import commerce.order.payment.application.dto.PreparePaymentCommand
import commerce.system.support.AbstractIntegrationTest
import commerce.system.support.FaultyCouponHttp.Mode
import commerce.system.support.TestClock
import io.github.resilience4j.circuitbreaker.CircuitBreaker
import io.kotest.matchers.ints.shouldBeGreaterThan
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Duration

class CouponCircuitBreakerIT : AbstractIntegrationTest() {
    private val couponCircuitBreaker: CircuitBreaker
        get() {
            return circuitBreakerRegistry.circuitBreaker("coupon")
        }

    @Test
    fun `예약 실패가 쌓이면 회로가 열려 쿠폰 서비스를 부르지 않고 503으로 돌리고 반열림에서 성공하면 닫힌다`() {
        repeat(FAILURES_TO_OPEN) { index ->
            faultyCouponHttp.fail("/reserve", Mode.FAIL_BEFORE)
            prepareWithCoupon(userId = index + 1L).code shouldBe "COUPON_UNAVAILABLE"
        }
        couponCircuitBreaker.state shouldBe CircuitBreaker.State.OPEN

        val userCouponId = issued(
            templateId = template(),
            userId = BLOCKED_USER,
        )
        prepareWithCoupon(
            userId = BLOCKED_USER,
            userCouponId = userCouponId,
        ).code shouldBe "COUPON_UNAVAILABLE"
        couponStatus(userCouponId) shouldBe "ISSUED"

        relayCouponCommandsService() shouldBeGreaterThan 0
        pendingOutbox() shouldBe FAILURES_TO_OPEN + 1

        couponCircuitBreaker.transitionToHalfOpenState()
        TestClock.advance(Duration.ofMinutes(1))
        relayAll()
        pendingOutbox() shouldBe 0
        couponCircuitBreaker.state shouldBe CircuitBreaker.State.CLOSED
        prepareWithCoupon(
            userId = BLOCKED_USER,
            userCouponId = userCouponId,
        ).code shouldBe "READY"
        couponStatus(userCouponId) shouldBe "RESERVED"
    }

    @Test
    fun `쿠폰 서비스의 업무 거절은 성공으로 세어 회로를 열지 않는다`() {
        val templateId = template(min = 50_000)
        repeat(FAILURES_TO_OPEN) { index ->
            val userId = index + 1L
            prepareWithCoupon(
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

    private fun prepareWithCoupon(
        userId: Long,
        userCouponId: Long = issued(
            templateId = template(),
            userId = userId,
        ),
    ): PayResult {
        return preparePaymentService(
            PreparePaymentCommand(
                orderId = orderOf(userId, product(20_000) to 1),
                userId = userId,
                userCouponId = userCouponId,
            ),
        )
    }

    private fun pendingOutbox(): Int {
        return orderDatabase
            .sql("SELECT COUNT(*) FROM outbox WHERE status = 'PENDING'")
            .query(Int::class.java)
            .single()
    }

    companion object {
        const val FAILURES_TO_OPEN = 5
        const val BLOCKED_USER = 100L
    }
}
