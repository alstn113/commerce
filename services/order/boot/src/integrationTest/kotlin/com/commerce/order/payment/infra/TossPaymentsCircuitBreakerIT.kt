package com.commerce.order.payment.infra

import com.commerce.order.FaultyTossPayments.Fault
import com.commerce.order.OrderIntegrationTest
import com.commerce.order.cancel.application.dto.CancelOrderCommand
import com.commerce.order.common.application.MonotonicClock
import com.commerce.order.common.application.PaymentPolicy
import com.commerce.order.common.domain.CancelFault
import com.commerce.order.ordering.application.OrderRepository
import com.commerce.order.payment.application.ConfirmPaymentService
import com.commerce.order.payment.application.PaymentAttemptRepository
import com.commerce.order.payment.application.PaymentGateway
import com.commerce.order.payment.application.PaymentResultHandler
import com.commerce.order.payment.application.dto.ConfirmPaymentCommand
import com.commerce.order.payment.application.dto.PayOutcome
import com.commerce.order.payment.application.dto.PreparePaymentCommand
import com.commerce.order.payment.application.exception.PgUnavailableException
import com.commerce.order.payment.domain.PaymentOutcome
import com.commerce.order.payment.infra.tosspayments.PgTimeoutException
import com.commerce.order.reconciliation.application.ReconcilePaymentsService
import com.commerce.support.TestClock
import io.github.resilience4j.circuitbreaker.CircuitBreaker
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class TossPaymentsCircuitBreakerIT : OrderIntegrationTest() {
    @Autowired lateinit var orderRepository: OrderRepository

    @Autowired lateinit var paymentAttemptRepository: PaymentAttemptRepository

    @Autowired lateinit var paymentGateway: PaymentGateway

    @Autowired lateinit var paymentResultHandler: PaymentResultHandler

    @Autowired lateinit var monotonicClock: MonotonicClock

    @Autowired lateinit var paymentPolicy: PaymentPolicy

    private val tossPaymentsCircuitBreaker: CircuitBreaker
        get() {
            return circuitBreakerRegistry.circuitBreaker("tosspayments")
        }

    @Test
    fun `조회 타임아웃이 쌓이면 승인 회로와 별개로 조회만 차단한다`() {
        fakeTossPayments.lookupDown = true
        repeat(FAILURES_TO_OPEN) {
            shouldThrow<PgTimeoutException> {
                paymentGateway.outcomeOf("key", "attempt", 1000)
            }
        }
        shouldThrow<PgUnavailableException> { paymentGateway.outcomeOf("key", "attempt", 1000) }
        fakeTossPayments.lookups.get() shouldBe FAILURES_TO_OPEN
        tossPaymentsCircuitBreaker.state shouldBe CircuitBreaker.State.CLOSED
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

        tossPaymentsCircuitBreaker.transitionToHalfOpenState()
        confirmPaymentService(command).outcome shouldBe PayOutcome.PAID
        orderStatus(orderId) shouldBe "PAID"
    }

    @Test
    fun `대조가 이미 승인을 보낸 시도는 사용자 승인이 회로에 막혀도 READY로 되돌리지 않고 결제로 끝난다`() {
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
        val userCommitted = CountDownLatch(1)
        val userResume = CountDownLatch(1)
        val reconcilerApproved = CountDownLatch(1)
        val reconcilerResume = CountDownLatch(1)
        val pausedUserService = ConfirmPaymentService(
            orderRepository = orderRepository,
            paymentAttemptRepository = paymentAttemptRepository,
            paymentGateway = object : PaymentGateway by paymentGateway {
                override fun confirm(paymentKey: String, attemptId: String, amount: Long): PaymentOutcome {
                    userCommitted.countDown()
                    userResume.await(WAIT_SECONDS, TimeUnit.SECONDS)
                    return paymentGateway.confirm(
                        paymentKey = paymentKey,
                        attemptId = attemptId,
                        amount = amount,
                    )
                }
            },
            paymentResultHandler = paymentResultHandler,
            clock = TestClock,
            transactionTemplate = transactionTemplate,
        )
        val pausedReconciler = ReconcilePaymentsService(
            paymentAttemptRepository = paymentAttemptRepository,
            paymentGateway = object : PaymentGateway by paymentGateway {
                override fun confirm(paymentKey: String, attemptId: String, amount: Long): PaymentOutcome {
                    val outcome = paymentGateway.confirm(
                        paymentKey = paymentKey,
                        attemptId = attemptId,
                        amount = amount,
                    )
                    reconcilerApproved.countDown()
                    reconcilerResume.await(WAIT_SECONDS, TimeUnit.SECONDS)
                    return outcome
                }
            },
            paymentResultHandler = paymentResultHandler,
            paymentPolicy = paymentPolicy,
            monotonicClock = monotonicClock,
            clock = TestClock,
        )
        val pool = Executors.newFixedThreadPool(2)
        try {
            val userResult = pool.submit<PayOutcome> { pausedUserService(command).outcome }
            userCommitted.await(WAIT_SECONDS, TimeUnit.SECONDS) shouldBe true
            TestClock.advance(paymentPolicy.payingReconcileAfter)
            val reconciled = pool.submit<Int> { pausedReconciler() }
            reconcilerApproved.await(WAIT_SECONDS, TimeUnit.SECONDS) shouldBe true
            tossPaymentsCircuitBreaker.transitionToOpenState()
            userResume.countDown()
            userResult.get(WAIT_SECONDS, TimeUnit.SECONDS) shouldBe PayOutcome.PG_UNAVAILABLE
            reconcilerResume.countDown()
            reconciled.get(WAIT_SECONDS, TimeUnit.SECONDS) shouldBe 1
        } finally {
            userResume.countDown()
            reconcilerResume.countDown()
            pool.shutdownNow()
        }

        fakeTossPayments.confirmCalls.get() shouldBe 1
        orderStatus(orderId) shouldBe "PAID"
        attempts(orderId).single().status shouldBe "APPROVED"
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
            idempotencyKey = UUID.randomUUID().toString(),
            quantities = null,
            fault = CancelFault.CUSTOMER,
        )

        shouldThrow<PgUnavailableException> { cancelOrderService(command) }
        fakeTossPayments.canceledAmount(attemptId) shouldBe 0
        orderStatus(orderId) shouldBe "PAID"
        cancelRequests(attemptId) shouldBe 1

        tossPaymentsCircuitBreaker.transitionToHalfOpenState()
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
        tossPaymentsCircuitBreaker.state shouldBe CircuitBreaker.State.CLOSED
        tossPaymentsCircuitBreaker.metrics.numberOfFailedCalls shouldBe 0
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
        tossPaymentsCircuitBreaker.state shouldBe CircuitBreaker.State.OPEN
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
        const val WAIT_SECONDS = 10L
    }
}
