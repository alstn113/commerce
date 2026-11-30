package com.commerce.coupon.usage.presentation.consumer

import com.commerce.coupon.usage.application.ConfirmUsageService
import com.commerce.coupon.usage.application.MessageSigner
import com.commerce.coupon.usage.application.ReleaseUsageService
import com.commerce.coupon.usage.application.RestoreUsageService
import com.commerce.coupon.usage.application.UsageResultPublisher
import com.commerce.coupon.usage.application.dto.ConfirmUsageCommand
import com.commerce.coupon.usage.application.dto.PublishUsageResultCommand
import com.commerce.coupon.usage.application.dto.ReleaseUsageCommand
import com.commerce.coupon.usage.application.dto.RestoreUsageCommand
import com.commerce.coupon.usage.application.dto.UsageCommandResult
import com.commerce.coupon.usage.application.dto.UsageOutcome
import com.commerce.coupon.usage.domain.CancelFault
import com.commerce.coupon.usage.domain.CommandSequence
import com.commerce.coupon.usage.domain.ReleaseReason
import com.commerce.coupon.usage.domain.UsageCommandType
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.mockk.clearAllMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.mockk.verifyOrder
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.springframework.kafka.support.Acknowledgment
import tools.jackson.core.JacksonException
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.time.Instant

class UsageCommandListenerTest :
    DescribeSpec({
        val confirmUsageService = mockk<ConfirmUsageService>()
        val releaseUsageService = mockk<ReleaseUsageService>()
        val restoreUsageService = mockk<RestoreUsageService>()
        val usageResultPublisher = mockk<UsageResultPublisher>(relaxed = true)
        val messageSigner = mockk<MessageSigner>()
        val acknowledgment = mockk<Acknowledgment>(relaxed = true)
        val listener =
            UsageCommandListener(
                confirmUsageService = confirmUsageService,
                releaseUsageService = releaseUsageService,
                restoreUsageService = restoreUsageService,
                usageResultPublisher = usageResultPublisher,
                messageSigner = messageSigner,
                objectMapper = jacksonObjectMapper(),
            )

        val confirmBody =
            """{"schemaVersion":1,"commandId":101,"type":"CONFIRM","orderId":55,"usageId":"a1_7","data":{"discountAmount":3000}}"""
        val releaseBody =
            """{"schemaVersion":1,"commandId":102,"type":"RELEASE","orderId":55,"usageId":"a1_7","data":{"reason":"PAYMENT_FAILED"}}"""

        val signature = "signed-by-test"

        beforeTest {
            clearAllMocks()
            every {
                messageSigner.sign(topic = "coupon-usage-commands", key = "55", value = any())
            } returns signature
        }

        fun recordOf(
            value: String,
            presentedSignature: String? = signature,
            key: String? = "55",
        ): ConsumerRecord<String, String> {
            val record = ConsumerRecord<String, String>("coupon-usage-commands", 0, 0L, key, value)
            if (presentedSignature != null) {
                record.headers().add(MessageSigner.SIGNATURE_HEADER, presentedSignature.toByteArray(Charsets.UTF_8))
            }
            return record
        }

        describe("명령 소비") {
            it("CONFIRM은 확정 서비스의 결과를 발행한 뒤에 ack한다") {
                val result = UsageCommandResult(UsageOutcome.CONFIRMED)
                every { confirmUsageService(any()) } returns result
                val body = confirmBody

                listener.on(recordOf(body), acknowledgment)

                verifyOrder {
                    confirmUsageService(
                        ConfirmUsageCommand(
                            usageId = "a1_7",
                            discountAmount = 3000,
                            sequence = CommandSequence.CONFIRM,
                        ),
                    )
                    usageResultPublisher.publish(
                        PublishUsageResultCommand(
                            commandId = 101,
                            orderId = 55,
                            usageId = "a1_7",
                            type = UsageCommandType.CONFIRM,
                            result = result,
                        ),
                    )
                    acknowledgment.acknowledge()
                }
            }

            it("RELEASE는 해제 서비스를 마지막 순번으로 부른다") {
                every { releaseUsageService(any()) } returns UsageCommandResult(UsageOutcome.RELEASED)
                val body = releaseBody

                listener.on(recordOf(body), acknowledgment)

                verify {
                    releaseUsageService(
                        ReleaseUsageCommand(
                            usageId = "a1_7",
                            reason = ReleaseReason.PAYMENT_FAILED,
                            sequence = CommandSequence.FINISH,
                        ),
                    )
                    acknowledgment.acknowledge()
                }
            }

            it("RESTORE는 복원 서비스를 마지막 순번으로 부르고 모르는 필드는 무시한다") {
                every { restoreUsageService(any()) } returns UsageCommandResult(UsageOutcome.CONFIRM_PENDING)
                val body =
                    """
                    {"schemaVersion":1,"commandId":103,"type":"RESTORE","orderId":55,"usageId":"a1_7","extra":1,
                     "data":{"cancelCompletedAt":"2026-11-27T01:02:03.456Z","fault":"SELLER","extra":2}}
                    """.trimIndent()

                listener.on(recordOf(body), acknowledgment)

                verify {
                    restoreUsageService(
                        RestoreUsageCommand(
                            usageId = "a1_7",
                            cancelCompletedAt = Instant.parse("2026-11-27T01:02:03.456Z"),
                            fault = CancelFault.SELLER,
                            sequence = CommandSequence.FINISH,
                        ),
                    )
                    acknowledgment.acknowledge()
                }
            }

            it("결과 발행이 실패하면 ack하지 않고 예외를 던진다") {
                every { confirmUsageService(any()) } returns UsageCommandResult(UsageOutcome.CONFIRMED)
                every { usageResultPublisher.publish(any()) } throws IllegalStateException("broker down")
                val body = confirmBody

                shouldThrow<IllegalStateException> { listener.on(recordOf(body), acknowledgment) }

                verify(exactly = 0) { acknowledgment.acknowledge() }
            }
        }

        describe("서명이 맞지 않는 명령") {
            it("서명 헤더가 없으면 IllegalArgumentException을 던지고 서비스도 발행도 ack도 없다") {
                shouldThrow<IllegalArgumentException> {
                    listener.on(recordOf(confirmBody, presentedSignature = null), acknowledgment)
                }

                verify(exactly = 0) {
                    confirmUsageService(any())
                    usageResultPublisher.publish(any())
                    acknowledgment.acknowledge()
                }
            }

            it("서명이 다르면 IllegalArgumentException을 던지고 서비스도 발행도 ack도 없다") {
                shouldThrow<IllegalArgumentException> {
                    listener.on(recordOf(confirmBody, presentedSignature = "forged"), acknowledgment)
                }

                verify(exactly = 0) {
                    confirmUsageService(any())
                    usageResultPublisher.publish(any())
                    acknowledgment.acknowledge()
                }
            }

            it("키가 없으면 NullPointerException이 아니라 IllegalArgumentException을 던진다") {
                shouldThrow<IllegalArgumentException> {
                    listener.on(recordOf(confirmBody, key = null), acknowledgment)
                }
            }
        }

        describe("읽을 수 없는 명령") {
            it("알 수 없는 type은 서비스도 발행도 ack도 없이 JSON 예외를 던진다") {
                val body =
                    """{"schemaVersion":1,"commandId":101,"type":"EXPIRE","orderId":55,"usageId":"a1_7","data":{}}"""

                shouldThrow<JacksonException> { listener.on(recordOf(body), acknowledgment) }

                verify(exactly = 0) {
                    confirmUsageService(any())
                    releaseUsageService(any())
                    restoreUsageService(any())
                    usageResultPublisher.publish(any())
                    acknowledgment.acknowledge()
                }
            }

            it("type에 맞는 data 값이 없으면 IllegalArgumentException을 던진다") {
                val body =
                    """{"schemaVersion":1,"commandId":101,"type":"CONFIRM","orderId":55,"usageId":"a1_7","data":{}}"""

                shouldThrow<IllegalArgumentException> { listener.on(recordOf(body), acknowledgment) }

                verify(exactly = 0) {
                    confirmUsageService(any())
                    usageResultPublisher.publish(any())
                    acknowledgment.acknowledge()
                }
            }

            it("지원하지 않는 schemaVersion은 서비스도 발행도 ack도 없이 예외를 던진다") {
                val body = confirmBody.replace("\"schemaVersion\":1", "\"schemaVersion\":2")

                shouldThrow<JacksonException> { listener.on(recordOf(body), acknowledgment) }

                verify(exactly = 0) {
                    confirmUsageService(any())
                    usageResultPublisher.publish(any())
                    acknowledgment.acknowledge()
                }
            }

            it("schemaVersion이 없으면 JSON 예외를 던진다") {
                val body = confirmBody.replace("\"schemaVersion\":1,", "")

                shouldThrow<JacksonException> { listener.on(recordOf(body), acknowledgment) }
            }

            it("data가 없으면 JSON 예외를 던진다") {
                val body = """{"schemaVersion":1,"commandId":101,"type":"CONFIRM","orderId":55,"usageId":"a1_7"}"""

                shouldThrow<JacksonException> { listener.on(recordOf(body), acknowledgment) }
            }

            it("JSON이 아니면 JSON 예외를 던진다") {
                shouldThrow<JacksonException> { listener.on(recordOf("{깨진 JSON"), acknowledgment) }
            }
        }
    })
