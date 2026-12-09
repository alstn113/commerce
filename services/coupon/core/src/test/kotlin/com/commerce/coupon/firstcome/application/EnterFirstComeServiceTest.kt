package com.commerce.coupon.firstcome.application

import com.commerce.coupon.common.application.FirstComeGate
import com.commerce.coupon.common.application.exception.CouponSoldOutException
import com.commerce.coupon.firstcome.application.dto.EnterFirstComeCommand
import com.commerce.coupon.firstcome.application.dto.IssueFirstComeCommand
import com.commerce.coupon.firstcome.application.dto.PendingIssueRequest
import com.commerce.coupon.firstcome.application.exception.FirstComeGateUnavailableException
import com.commerce.coupon.firstcome.application.exception.IssueRequestAcceptanceUnavailableException
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.mockk.every
import io.mockk.justRun
import io.mockk.mockk
import io.mockk.verify
import java.time.Clock
import java.time.Instant

class EnterFirstComeServiceTest :
    DescribeSpec({
        val command = EnterFirstComeCommand(templateId = 1, userId = 7)
        val request = PendingIssueRequest("1-0", IssueFirstComeCommand(1, 7, Instant.EPOCH))
        val winningGate =
            mockk<FirstComeGate> {
                every { enter(templateId = 1, userId = 7, now = any()) } returns
                    FirstComeGate.Decision.Accepted(request.streamId, request.command.requestedAt)
            }

        describe("Kafka ACK를 접수 기준으로 사용") {
            it("발행 확인에 실패하면 503 예외를 내고 같은 사용자가 기존 자리로 다시 발행할 수 있다") {
                val publisher = mockk<IssueRequestPublisher>()
                every { publisher.publish(any()) } throws IllegalStateException("ack timeout")
                val outbox = mockk<IssueRequestOutbox>()
                justRun { outbox.remove(request) }
                val service =
                    EnterFirstComeService(winningGate, PublishIssueRequest(publisher, outbox), Clock.systemUTC())

                shouldThrow<IssueRequestAcceptanceUnavailableException> {
                    service(command)
                }

                verify(exactly = 0) { outbox.remove(any()) }
                justRun { publisher.publish(any()) }
                service(command)
                verify(exactly = 2) { publisher.publish(request.command) }
                verify(exactly = 1) { outbox.remove(request) }
            }

            it("Valkey에서 품절이면 Kafka에 발행하지 않는다") {
                val gate = mockk<FirstComeGate>()
                every { gate.enter(any(), any(), any()) } returns FirstComeGate.Decision.SoldOut
                val publisher = mockk<IssueRequestPublisher>()
                val service = EnterFirstComeService(gate, PublishIssueRequest(publisher, mockk()), Clock.systemUTC())

                shouldThrow<CouponSoldOutException> {
                    service(command)
                }
                verify(exactly = 0) { publisher.publish(any()) }
            }

            it("Valkey 연결에 실패하면 Kafka에 발행하지 않는다") {
                val gate = mockk<FirstComeGate>()
                every { gate.enter(any(), any(), any()) } throws IllegalStateException("redis down")
                val publisher = mockk<IssueRequestPublisher>()
                val service = EnterFirstComeService(gate, PublishIssueRequest(publisher, mockk()), Clock.systemUTC())

                shouldThrow<FirstComeGateUnavailableException> {
                    service(command)
                }
                verify(exactly = 0) { publisher.publish(any()) }
            }
        }
    })
