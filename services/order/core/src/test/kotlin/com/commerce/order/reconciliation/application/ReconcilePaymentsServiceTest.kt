package com.commerce.order.reconciliation.application

import com.commerce.order.common.application.MonotonicClock
import com.commerce.order.common.application.PaymentPolicy
import com.commerce.order.payment.application.PaymentAttemptRepository
import com.commerce.order.payment.application.PaymentGateway
import com.commerce.order.payment.application.dto.StuckAttempt
import com.commerce.order.payment.domain.AttemptStatus
import com.commerce.order.payment.domain.PaymentOutcome
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.time.Clock
import java.time.Duration
import java.time.Instant

class ReconcilePaymentsServiceTest :
    FunSpec({
        test("건별로 선점 시각을 읽고 조회 중 실행 시간이 소진되면 재전송과 다음 선점을 멈춘다") {
            val clock = mockk<Clock>()
            val monotonicClock = mockk<MonotonicClock>()
            val paymentGateway = mockk<PaymentGateway>()
            val paymentAttemptRepository = mockk<PaymentAttemptRepository>()
            val start = Instant.EPOCH.plusSeconds(120)
            val first = StuckAttempt("first", 1, "key", 1000, Instant.EPOCH, AttemptStatus.PAYING, Instant.EPOCH)
            val second = first.copy(id = "second", paymentKey = "second-key")
            val last = first.copy(id = "last")
            var elapsed = Duration.ZERO
            every { clock.instant() } answers { start.plus(elapsed) }
            every { monotonicClock.nanoTime() } answers { elapsed.toNanos() }
            every { paymentAttemptRepository.findStuck(any(), any(), any()) } returns listOf(first, second, last)
            every { paymentAttemptRepository.claim(any(), any()) } returns true
            every { paymentGateway.outcomeOf("key", "first", 1000) } answers {
                elapsed = Duration.ofSeconds(4)
                PaymentOutcome.UNKNOWN
            }
            every { paymentGateway.outcomeOf("second-key", "second", 1000) } answers {
                elapsed = Duration.ofSeconds(50)
                null
            }
            val reconcilePaymentsService = ReconcilePaymentsService(
                paymentAttemptRepository = paymentAttemptRepository,
                paymentGateway = paymentGateway,
                paymentResultHandler = mockk(relaxed = true),
                paymentPolicy = PaymentPolicy(
                    payLimit = Duration.ofMinutes(15),
                    payingReconcileAfter = Duration.ofSeconds(90),
                    unknownReconcileAfter = Duration.ofMinutes(1),
                    manualReviewAfter = Duration.ofMinutes(30),
                ),
                clock = clock,
                monotonicClock = monotonicClock,
            )

            reconcilePaymentsService() shouldBe 2

            verify(exactly = 1) { paymentAttemptRepository.claim(second, start.plusSeconds(4)) }
            verify(exactly = 0) { paymentAttemptRepository.claim(last, any()) }
            verify(exactly = 0) { paymentGateway.confirm(any(), any(), any()) }
        }
    })
