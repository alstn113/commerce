package com.daon.commerce.order.payment.application

import com.daon.commerce.order.ordering.application.OrderEventRecorder
import com.daon.commerce.order.ordering.application.port.OrderRepository
import com.daon.commerce.order.outbox.application.port.CouponOutboxRepository
import com.daon.commerce.order.outbox.domain.CouponCommandType
import com.daon.commerce.order.outbox.domain.CouponReply
import com.daon.commerce.order.outbox.domain.RejectKind
import com.daon.commerce.order.outbox.domain.event.OrderEvent
import com.daon.commerce.order.payment.application.dto.ReceiveCouponReplyCommand
import com.daon.commerce.order.payment.application.port.PaymentAttemptRepository
import com.daon.commerce.order.payment.domain.AttemptStatus
import io.kotest.core.spec.style.DescribeSpec
import io.mockk.clearAllMocks
import io.mockk.confirmVerified
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class ReceiveCouponReplyServiceTest :
    DescribeSpec({
        val now = Instant.parse("2026-11-26T00:00:00Z")
        val couponOutboxRepository = mockk<CouponOutboxRepository>()
        val orderRepository = mockk<OrderRepository>(relaxed = true)
        val paymentAttemptRepository = mockk<PaymentAttemptRepository>(relaxed = true)
        val orderEventRecorder = mockk<OrderEventRecorder>(relaxed = true)
        val receiveCouponReplyService = ReceiveCouponReplyService(
            couponOutboxRepository = couponOutboxRepository,
            orderRepository = orderRepository,
            paymentAttemptRepository = paymentAttemptRepository,
            orderEventRecorder = orderEventRecorder,
            clock = Clock.fixed(now, ZoneOffset.UTC),
        )

        fun commandOf(
            type: CouponCommandType,
            reply: CouponReply,
        ): ReceiveCouponReplyCommand {
            return ReceiveCouponReplyCommand(
                commandId = 5,
                orderId = 7,
                usageId = "a_9",
                type = type,
                reply = reply,
            )
        }

        fun stubFinish(
            done: Boolean,
            finished: Boolean,
            type: CouponCommandType,
        ) {
            every {
                couponOutboxRepository.finish(
                    id = 5,
                    orderId = 7,
                    usageId = "a_9",
                    type = type,
                    done = done,
                    result = any(),
                )
            } returns finished
        }

        beforeTest {
            clearAllMocks()
        }

        describe("최종 결과") {
            it("해제가 끝나면 시도를 해제 중에서 닫힘으로 옮긴다") {
                stubFinish(done = true, finished = true, type = CouponCommandType.RELEASE)

                receiveCouponReplyService(
                    commandOf(CouponCommandType.RELEASE, CouponReply.Done("RELEASED", null, null)),
                )

                verify {
                    paymentAttemptRepository.moveByUsage(
                        usageId = "a_9",
                        from = AttemptStatus.RELEASING,
                        to = AttemptStatus.CLOSED,
                        now = now,
                    )
                }
            }

            it("복원 결과를 주문에 기록하고 보상이면 보상 쿠폰 사건을 한 번 남긴다") {
                stubFinish(done = true, finished = true, type = CouponCommandType.RESTORE)
                every { orderRepository.findUserId(7) } returns 3

                receiveCouponReplyService(
                    commandOf(
                        CouponCommandType.RESTORE,
                        CouponReply.Done("COMPENSATED", 42, "2026-12-03T03:00:00Z"),
                    ),
                )

                verify(exactly = 1) { orderRepository.updateCouponResult(orderId = 7, result = "COMPENSATED") }
                verify(exactly = 1) {
                    orderEventRecorder.record(
                        orderId = 7,
                        userId = 3,
                        event = OrderEvent.CouponCompensated(couponId = 42, expiresAt = "2026-12-03T03:00:00Z"),
                    )
                }
            }

            it("보상이 아닌 복원 결과는 주문에만 기록하고 사건을 남기지 않는다") {
                stubFinish(done = true, finished = true, type = CouponCommandType.RESTORE)

                receiveCouponReplyService(
                    commandOf(CouponCommandType.RESTORE, CouponReply.Done("NOT_RESTORED", null, null)),
                )

                verify(exactly = 1) { orderRepository.updateCouponResult(orderId = 7, result = "NOT_RESTORED") }
                verify(exactly = 0) { orderEventRecorder.record(any(), any(), any()) }
            }

            it("확정이 처리되지 않는 거절이면 주문을 보류한다") {
                stubFinish(done = false, finished = true, type = CouponCommandType.CONFIRM)

                receiveCouponReplyService(
                    commandOf(
                        CouponCommandType.CONFIRM,
                        CouponReply.Rejected(RejectKind.UNPROCESSABLE, "AMOUNT_MISMATCH", "UNPROCESSABLE"),
                    ),
                )

                verify(exactly = 1) { orderRepository.hold(7) }
            }

            it("확정의 그 밖의 거절은 주문을 보류하지 않는다") {
                stubFinish(done = false, finished = true, type = CouponCommandType.CONFIRM)

                receiveCouponReplyService(
                    commandOf(
                        CouponCommandType.CONFIRM,
                        CouponReply.Rejected(RejectKind.CONFLICT, "NO_RESERVATION", "CONFLICT"),
                    ),
                )

                verify(exactly = 0) { orderRepository.hold(any()) }
            }

            it("해제가 최종 거절되면 시도를 사람이 볼 상태로 옮긴다") {
                stubFinish(done = false, finished = true, type = CouponCommandType.RELEASE)

                receiveCouponReplyService(
                    commandOf(
                        CouponCommandType.RELEASE,
                        CouponReply.Rejected(RejectKind.CONFLICT, "ALREADY_CONFIRMED", "CONFLICT"),
                    ),
                )

                verify {
                    paymentAttemptRepository.moveByUsage(
                        usageId = "a_9",
                        from = AttemptStatus.RELEASING,
                        to = AttemptStatus.MANUAL_REVIEW,
                        now = now,
                    )
                }
            }

            it("행을 닫지 못했으면 어떤 후속 처리도 하지 않는다") {
                listOf(
                    CouponCommandType.CONFIRM to CouponReply.Rejected(RejectKind.UNPROCESSABLE, "X", "Y"),
                    CouponCommandType.RELEASE to CouponReply.Rejected(RejectKind.CONFLICT, "X", "Y"),
                    CouponCommandType.RELEASE to CouponReply.Done("RELEASED", null, null),
                    CouponCommandType.RESTORE to CouponReply.Done("COMPENSATED", 42, "2026-12-03T03:00:00Z"),
                ).forEach { (type, reply) ->
                    stubFinish(done = reply is CouponReply.Done, finished = false, type = type)

                    receiveCouponReplyService(commandOf(type, reply))
                }

                confirmVerified(orderRepository, paymentAttemptRepository, orderEventRecorder)
            }
        }

        describe("다시 보내라는 결과") {
            it("지금까지의 시도 횟수에 맞는 백오프 뒤로 보낸 행을 대기로 돌린다") {
                every { couponOutboxRepository.attemptsOf(5) } returns 3
                every {
                    couponOutboxRepository.postpone(
                        id = 5,
                        orderId = 7,
                        usageId = "a_9",
                        type = CouponCommandType.RESTORE,
                        nextAttemptAt = now.plusSeconds(8),
                        why = "RETRY CONFIRM_PENDING",
                    )
                } returns true

                receiveCouponReplyService(
                    commandOf(CouponCommandType.RESTORE, CouponReply.RetryLater("RETRY CONFIRM_PENDING")),
                )

                verify(exactly = 1) {
                    couponOutboxRepository.postpone(
                        id = 5,
                        orderId = 7,
                        usageId = "a_9",
                        type = CouponCommandType.RESTORE,
                        nextAttemptAt = now.plusSeconds(8),
                        why = "RETRY CONFIRM_PENDING",
                    )
                }
                confirmVerified(orderRepository, paymentAttemptRepository, orderEventRecorder)
            }
        }
    })
