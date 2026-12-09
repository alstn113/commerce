package com.commerce.coupon.firstcome.application

import com.commerce.coupon.common.application.FirstComeGate
import com.commerce.coupon.common.application.exception.CouponSoldOutException
import com.commerce.coupon.firstcome.application.dto.EnterFirstComeCommand
import com.commerce.coupon.firstcome.application.exception.FirstComeGateUnavailableException
import com.commerce.coupon.firstcome.application.exception.IssueRequestAcceptanceUnavailableException
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.mockk.every
import io.mockk.justRun
import io.mockk.mockk
import io.mockk.verify
import java.time.Clock

class EnterFirstComeServiceTest :
    DescribeSpec({
        val command = EnterFirstComeCommand(templateId = 1, userId = 7)
        val winningGate =
            mockk<FirstComeGate> {
                every { enter(templateId = 1, userId = 7, now = any()) } returns FirstComeGate.Decision.SLOT_CLAIMED
            }

        describe("Kafka ACK를 접수 기준으로 사용") {
            it("발행 확인에 실패하면 503 예외를 내고 같은 사용자가 기존 자리로 다시 발행할 수 있다") {
                every { winningGate.enter(templateId = 1, userId = 7, now = any()) } returnsMany
                    listOf(FirstComeGate.Decision.SLOT_CLAIMED, FirstComeGate.Decision.SLOT_ALREADY_CLAIMED)
                val publisher = mockk<IssueRequestPublisher>()
                every { publisher.publish(any()) } throws IllegalStateException("ack timeout")
                val service = EnterFirstComeService(winningGate, publisher, Clock.systemUTC())

                shouldThrow<IssueRequestAcceptanceUnavailableException> {
                    service(command)
                }

                justRun { publisher.publish(any()) }
                service(command)
                verify(exactly = 2) { publisher.publish(match { it.templateId == 1L && it.userId == 7L }) }
            }

            it("Valkey에서 품절이면 Kafka에 발행하지 않는다") {
                val gate = mockk<FirstComeGate>()
                every { gate.enter(any(), any(), any()) } returns FirstComeGate.Decision.SOLD_OUT
                val publisher = mockk<IssueRequestPublisher>()
                val service = EnterFirstComeService(gate, publisher, Clock.systemUTC())

                shouldThrow<CouponSoldOutException> {
                    service(command)
                }
                verify(exactly = 0) { publisher.publish(any()) }
            }

            it("Valkey 연결에 실패하면 Kafka에 발행하지 않는다") {
                val gate = mockk<FirstComeGate>()
                every { gate.enter(any(), any(), any()) } throws IllegalStateException("redis down")
                val publisher = mockk<IssueRequestPublisher>()
                val service = EnterFirstComeService(gate, publisher, Clock.systemUTC())

                shouldThrow<FirstComeGateUnavailableException> {
                    service(command)
                }
                verify(exactly = 0) { publisher.publish(any()) }
            }
        }
    })
