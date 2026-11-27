package com.daon.commerce.coupon.firstcome.application

import com.daon.commerce.coupon.common.application.port.FirstComeGatePort
import com.daon.commerce.coupon.firstcome.application.dto.EnterFirstComeCommand
import com.daon.commerce.coupon.firstcome.application.exception.EntryAcceptUnavailableException
import com.daon.commerce.coupon.firstcome.application.exception.FirstComeGateUnavailableException
import com.daon.commerce.coupon.firstcome.application.port.FirstComeEntryRepository
import com.daon.commerce.coupon.firstcome.application.port.IssueRequestPublishPort
import io.kotest.assertions.throwables.shouldNotThrowAny
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.time.Clock

class EnterFirstComeServiceTest :
    DescribeSpec({
        val command = EnterFirstComeCommand(templateId = 1, userId = 7)
        val winningGate =
            mockk<FirstComeGatePort> {
                every { enter(templateId = 1, userId = 7, now = any()) } returns FirstComeGatePort.Entry.WON
            }

        describe("선착순 응모: 202의 기준은 DB 접수 기록") {
            it("DB 접수가 되면 큐 발행이 실패해도 되돌리지 않고 202(재발행 배치가 메움)") {
                val issueRequestPublishPort =
                    mockk<IssueRequestPublishPort> {
                        every { publish(any()) } throws IllegalStateException("ack timeout")
                    }
                val service =
                    EnterFirstComeService(
                        firstComeGatePort = winningGate,
                        firstComeEntryRepository = mockk(relaxed = true),
                        issueRequestPublishPort = issueRequestPublishPort,
                        clock = Clock.systemUTC(),
                    )
                shouldNotThrowAny {
                    service(command)
                }
                verify(exactly = 1) { issueRequestPublishPort.publish(any()) }
            }
            it("DB 접수가 안 되면 큐에 넣지 않고 503(자리는 남아 같은 사람의 재시도로 이어짐)") {
                val firstComeEntryRepository =
                    mockk<FirstComeEntryRepository> {
                        every { accept(any(), any(), any()) } throws IllegalStateException("db down")
                    }
                val issueRequestPublishPort = mockk<IssueRequestPublishPort>(relaxed = true)
                val service =
                    EnterFirstComeService(
                        firstComeGatePort = winningGate,
                        firstComeEntryRepository = firstComeEntryRepository,
                        issueRequestPublishPort = issueRequestPublishPort,
                        clock = Clock.systemUTC(),
                    )
                shouldThrow<EntryAcceptUnavailableException> {
                    service(command)
                }
                verify(exactly = 0) { issueRequestPublishPort.publish(any()) }
            }
            it("판정(Redis)이 안 되면 DB로 대신 받지 않고 503으로 닫힌다") {
                val brokenGate =
                    mockk<FirstComeGatePort> {
                        every { enter(any(), any(), any()) } throws IllegalStateException("redis down")
                    }
                val service =
                    EnterFirstComeService(
                        firstComeGatePort = brokenGate,
                        firstComeEntryRepository = mockk(),
                        issueRequestPublishPort = mockk(),
                        clock = Clock.systemUTC(),
                    )
                shouldThrow<FirstComeGateUnavailableException> {
                    service(command)
                }
            }
        }
    })
