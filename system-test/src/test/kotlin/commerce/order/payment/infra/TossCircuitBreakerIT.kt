package commerce.order.payment.infra

import commerce.order.cancel.application.dto.CancelOrderCommand
import commerce.order.common.domain.CancelFault
import commerce.order.payment.application.dto.ConfirmPaymentCommand
import commerce.order.payment.application.dto.PayOutcome
import commerce.order.payment.application.dto.PreparePaymentCommand
import commerce.order.payment.application.exception.PgUnavailableException
import commerce.order.payment.infra.toss.FakeTossPayments.Fault
import commerce.system.support.AbstractIntegrationTest
import io.github.resilience4j.circuitbreaker.CircuitBreaker
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class TossCircuitBreakerIT : AbstractIntegrationTest() {
    private val tossCircuitBreaker: CircuitBreaker
        get() {
            return circuitBreakerRegistry.circuitBreaker("toss")
        }

    @Test
    fun `승인 타임아웃이 쌓이면 회로가 열려 PG를 부르지 않고 주문을 PENDING으로 되돌리고 반열림에서 같은 시도로 결제된다`() {
        openByTimeouts()
        val orderId = orderOf(BLOCKED_USER, product(20_000) to 1)
        val prepared = preparePaymentService(
            PreparePaymentCommand(
                orderId = orderId,
                userId = BLOCKED_USER,
                userCouponId = null,
            ),
        )
        val command = ConfirmPaymentCommand(
            orderId = orderId,
            userId = BLOCKED_USER,
            attemptId = prepared.attemptId!!,
            paymentKey = widget(prepared),
            amount = prepared.amount!!,
        )
        val confirmCallsBefore = fakeTossPayments.confirmCalls.get()

        confirmPaymentService(command).outcome shouldBe PayOutcome.PG_UNAVAILABLE
        fakeTossPayments.confirmCalls.get() shouldBe confirmCallsBefore
        orderStatus(orderId) shouldBe "PENDING"
        attempts(orderId).single().status shouldBe "READY"

        tossCircuitBreaker.transitionToHalfOpenState()
        confirmPaymentService(command).outcome shouldBe PayOutcome.PAID
        orderStatus(orderId) shouldBe "PAID"
    }

    @Test
    fun `회로가 열린 동안 취소는 PG를 부르지 않고 남겨 두었다가 반열림에서 같은 키로 보낸다`() {
        val orderId = orderOf(BLOCKED_USER, product(20_000) to 1)
        pay(
            orderId = orderId,
            userId = BLOCKED_USER,
        ).code shouldBe "PAID"
        val attemptId = attempts(orderId).single().attemptId
        openByTimeouts(FAILURES_TO_OPEN - 1)
        val command = CancelOrderCommand(
            orderId = orderId,
            userId = BLOCKED_USER,
            quantities = null,
            fault = CancelFault.CUSTOMER,
        )

        shouldThrow<PgUnavailableException> { cancelOrderService(command) }
        fakeTossPayments.canceledAmount(attemptId) shouldBe 0
        orderStatus(orderId) shouldBe "PAID"
        cancelRequests(attemptId) shouldBe 1

        tossCircuitBreaker.transitionToHalfOpenState()
        cancelOrderService(command) shouldBe 20_000L
        fakeTossPayments.canceledAmount(attemptId) shouldBe 20_000L
        cancelRequests(attemptId) shouldBe 1
    }

    @Test
    fun `카드 거절은 성공으로 세어 회로를 열지 않는다`() {
        repeat(FAILURES_TO_OPEN) { index ->
            fakeTossPayments.inject(Fault.DECLINE)
            val userId = index + 1L
            pay(
                orderId = orderOf(userId, product(20_000) to 1),
                userId = userId,
            ).code shouldBe "CARD_DECLINED"
        }
        tossCircuitBreaker.state shouldBe CircuitBreaker.State.CLOSED
        tossCircuitBreaker.metrics.numberOfFailedCalls shouldBe 0
    }

    private fun openByTimeouts(timeouts: Int = FAILURES_TO_OPEN) {
        fakeTossPayments.down = true
        repeat(timeouts) { index ->
            val userId = index + 1L
            pay(
                orderId = orderOf(userId, product(20_000) to 1),
                userId = userId,
            ).code shouldBe "PAYMENT_UNKNOWN"
        }
        fakeTossPayments.down = false
        tossCircuitBreaker.state shouldBe CircuitBreaker.State.OPEN
    }

    private fun cancelRequests(attemptId: String): Int {
        return orderDatabase
            .sql("SELECT COUNT(*) FROM pg_cancel_requests WHERE attempt_id = ?")
            .param(attemptId)
            .query(Int::class.java)
            .single()
    }

    companion object {
        const val FAILURES_TO_OPEN = 5
        const val BLOCKED_USER = 100L
    }
}
