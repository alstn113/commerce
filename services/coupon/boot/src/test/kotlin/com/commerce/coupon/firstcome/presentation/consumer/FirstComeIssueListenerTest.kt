package com.commerce.coupon.firstcome.presentation.consumer

import com.commerce.coupon.firstcome.application.IssueFirstComeBatchService
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.mockk.clearAllMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.mockk.verifyOrder
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.springframework.kafka.listener.BatchListenerFailedException
import org.springframework.kafka.support.Acknowledgment
import tools.jackson.module.kotlin.jacksonObjectMapper

class FirstComeIssueListenerTest :
    DescribeSpec({
        val issueFirstComeBatchService = mockk<IssueFirstComeBatchService>()
        val acknowledgment = mockk<Acknowledgment>(relaxed = true)
        val listener =
            FirstComeIssueListener(
                issueFirstComeBatchService = issueFirstComeBatchService,
                objectMapper = jacksonObjectMapper(),
            )

        val body = """{"schemaVersion":1,"templateId":7,"userId":1001,"requestedAt":"2026-11-27T01:02:03.456Z"}"""

        beforeTest {
            clearAllMocks()
        }

        fun recordOf(value: String): ConsumerRecord<String, String> {
            return ConsumerRecord("coupon-issue-requests", 0, 0L, "7", value)
        }

        describe("발급 접수 소비") {
            it("발급 서비스를 부른 뒤에 ack한다") {
                every { issueFirstComeBatchService(any(), any()) } returns Unit

                listener.on(listOf(recordOf(body)), acknowledgment)

                verifyOrder {
                    issueFirstComeBatchService(7L, listOf(1001L))
                    acknowledgment.acknowledge()
                }
            }

            it("모르는 필드는 무시한다") {
                every { issueFirstComeBatchService(any(), any()) } returns Unit

                listener.on(listOf(recordOf(body.replace("}", ""","extra":{"a":1}}"""))), acknowledgment)

                verify(exactly = 1) { acknowledgment.acknowledge() }
            }

            it("발급이 실패하면 ack하지 않고 예외를 던진다") {
                every { issueFirstComeBatchService(any(), any()) } throws IllegalStateException("db down")

                shouldThrow<IllegalStateException> { listener.on(listOf(recordOf(body)), acknowledgment) }

                verify(exactly = 0) { acknowledgment.acknowledge() }
            }
        }

        describe("읽을 수 없는 접수") {
            listOf(
                "깨진 JSON" to "{깨진 JSON",
                "지원하지 않는 schemaVersion" to body.replace("\"schemaVersion\":1", "\"schemaVersion\":2"),
                "schemaVersion 없음" to body.replace("\"schemaVersion\":1,", ""),
                "templateId가 숫자가 아님" to body.replace("\"templateId\":7", "\"templateId\":\"가\""),
                "userId 없음" to body.replace("\"userId\":1001,", ""),
                "requestedAt 없음" to body.replace(",\"requestedAt\":\"2026-11-27T01:02:03.456Z\"", ""),
                "requestedAt을 읽을 수 없음" to body.replace("2026-11-27T01:02:03.456Z", "어제"),
            ).forEach { (name, unreadable) ->
                it("$name: 서비스도 ack도 없이 실패한 레코드를 알려 DLT로 보낸다") {
                    val record = recordOf(unreadable)
                    val failure =
                        shouldThrow<BatchListenerFailedException> {
                            listener.on(listOf(record), acknowledgment)
                        }
                    failure.record shouldBe record

                    verify(exactly = 0) {
                        issueFirstComeBatchService(any(), any())
                        acknowledgment.acknowledge()
                    }
                }
            }
        }
    })
