package com.daon.commerce.order.payment.application

import com.daon.commerce.order.outbox.application.port.CouponOutboxRepository
import com.daon.commerce.order.outbox.domain.CouponCommand
import com.daon.commerce.order.outbox.domain.ReleaseReason
import com.daon.commerce.order.payment.application.port.PaymentAttemptRepository
import com.daon.commerce.order.payment.domain.AttemptStatus
import com.daon.commerce.order.payment.domain.PaymentAttempt
import io.kotest.core.spec.style.DescribeSpec
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class AttemptReleaseHandlerTest :
    DescribeSpec({
        describe("만료와 결제 준비가 겹칠 때") {
            it("읽은 뒤 시도가 RESERVING → READY로 바뀌어도 쿠폰 해제를 보낸다") {
                val now = Instant.parse("2026-11-26T00:00:00Z")
                val couponOutboxRepository = mockk<CouponOutboxRepository>(relaxed = true)
                val paymentAttemptRepository = mockk<PaymentAttemptRepository>(relaxed = true)
                val readAttempt = PaymentAttempt(
                    id = "a",
                    orderId = 1,
                    status = AttemptStatus.RESERVING,
                    userCouponId = 9,
                    usageId = "a_9",
                    discount = 0,
                    amount = null,
                )
                every { paymentAttemptRepository.attemptsOf(1, any()) } returns listOf(readAttempt)
                val from = slot<Set<AttemptStatus>>()
                every {
                    paymentAttemptRepository.move(
                        id = "a",
                        from = capture(from),
                        to = AttemptStatus.RELEASING,
                        now = now,
                    )
                } answers { AttemptStatus.READY in from.captured }

                val attemptReleaseHandler = AttemptReleaseHandler(
                    paymentAttemptRepository = paymentAttemptRepository,
                    couponOutboxRepository = couponOutboxRepository,
                    clock = Clock.fixed(now, ZoneOffset.UTC),
                )
                attemptReleaseHandler.releaseUnpaid(1)

                verify {
                    couponOutboxRepository.enqueue(
                        orderId = 1,
                        usageId = "a_9",
                        command = CouponCommand.Release(ReleaseReason.EXPIRED_UNPAID),
                        now = now,
                    )
                }
            }
        }
    })
