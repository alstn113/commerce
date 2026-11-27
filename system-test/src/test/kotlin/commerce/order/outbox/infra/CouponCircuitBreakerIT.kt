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
        pendingOutbox() shouldBe FAILURES_TO_OPEN
        outboxRows().map { row -> row.third } shouldBe List(FAILURES_TO_OPEN) { 0 }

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
    fun `쿠폰 확정이 429를 받으면 실패로 닫지 않고 다음 회차에 다시 보내 쿠폰을 쓴다`() {
        val userCouponId = issued(
            templateId = template(),
            userId = BLOCKED_USER,
        )
        val orderId = orderOf(BLOCKED_USER, product(20_000) to 1)
        faultyCouponHttp.fail("/confirm", Mode.TOO_MANY_REQUESTS)
        pay(
            orderId = orderId,
            userId = BLOCKED_USER,
            userCouponId = userCouponId,
        ).code shouldBe "PAID"

        relayCouponCommandsService() shouldBe 1
        outboxRows().single().second shouldBe "PENDING"

        TestClock.advance(Duration.ofMinutes(1))
        relayAll()
        outboxRows().single().second shouldBe "DONE"
        couponStatus(userCouponId) shouldBe "USED"
        orderStatus(orderId) shouldBe "PAID"
    }

    @Test
    fun `쿠폰 해제가 429를 받으면 시도를 사람 확인으로 넘기지 않고 다음 회차에 풀어 닫는다`() {
        val userCouponId = issued(
            templateId = template(),
            userId = BLOCKED_USER,
        )
        prepareWithCoupon(
            userId = BLOCKED_USER,
            userCouponId = userCouponId,
        ).code shouldBe "READY"
        TestClock.advance(Duration.ofMinutes(16))
        expireUnpaidOrdersService()
        faultyCouponHttp.fail("/release", Mode.TOO_MANY_REQUESTS)

        relayCouponCommandsService() shouldBe 1
        attemptStatuses() shouldBe listOf("RELEASING")

        TestClock.advance(Duration.ofMinutes(1))
        relayAll()
        couponStatus(userCouponId) shouldBe "ISSUED"
        attemptStatuses() shouldBe listOf("CLOSED")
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

    private fun attemptStatuses(): List<String> {
        return orderDatabase
            .sql("SELECT status FROM payment_attempts WHERE user_coupon_id IS NOT NULL ORDER BY created_at")
            .query { resultSet, _ -> resultSet.getString(1) }
            .list()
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
