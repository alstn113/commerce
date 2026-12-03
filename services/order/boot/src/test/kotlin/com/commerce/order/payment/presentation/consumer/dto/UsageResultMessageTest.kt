package com.commerce.order.payment.presentation.consumer.dto

import com.commerce.order.outbox.domain.CouponCommandType
import com.commerce.order.outbox.domain.CouponReply
import com.commerce.order.outbox.domain.RejectKind
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import tools.jackson.core.JacksonException
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.io.File
import java.time.format.DateTimeParseException

class UsageResultMessageTest :
    DescribeSpec({
        val rootDirectory = generateSequence(File("").absoluteFile) { directory -> directory.parentFile }
            .first { directory -> File(directory, "settings.gradle.kts").exists() }
        val objectMapper = jacksonObjectMapper()

        fun fixture(name: String): String {
            return File(rootDirectory, "tests/support/src/main/resources/contracts/coupon-usage-results/v1/$name.json")
                .readText()
        }

        fun replyOf(body: String): CouponReply {
            return objectMapper.readValue(body, UsageResultMessage::class.java).toCommand().reply
        }

        describe("쿠폰이 발행하는 결과 fixture") {
            it("확정 완료는 Done으로 읽고 식별자를 그대로 옮긴다") {
                val command = objectMapper
                    .readValue(fixture("CONFIRM-CONFIRMED"), UsageResultMessage::class.java)
                    .toCommand()

                command.reference.commandId shouldBe 101
                command.reference.orderId shouldBe 55
                command.reference.usageId shouldBe "c4b1e1b0-7c53-4a3a-8d0e-0f6f4a5b2c11_9"
                command.reference.type shouldBe CouponCommandType.CONFIRM
                command.reply shouldBe
                    CouponReply.Done(result = "CONFIRMED", compensationCouponId = null, expiresAt = null)
            }

            it("해제·복원 완료는 복원 결과를 Done.result로 옮긴다") {
                replyOf(fixture("RELEASE-RELEASED")) shouldBe CouponReply.Done("RELEASED", null, null)
                replyOf(fixture("RESTORE-RESTORED")) shouldBe CouponReply.Done("RESTORED", null, null)
            }

            it("확정이 거절된 사용 건의 복원은 해제로 끝나도 완료로 읽는다") {
                val released = fixture(
                    "RESTORE-RESTORED",
                ).replace("\"outcome\":\"RESTORED\"", "\"outcome\":\"RELEASED\"")

                replyOf(released) shouldBe CouponReply.Done("RELEASED", null, null)
            }

            it("보상 복원은 보상 쿠폰 id와 만료 시각을 함께 옮긴다") {
                replyOf(fixture("RESTORE-COMPENSATED")) shouldBe
                    CouponReply.Done("COMPENSATED", 42, "2026-12-03T03:00:00Z")
            }

            it("선행 상태가 아직 없으면 다시 보내라는 결과로 읽는다") {
                replyOf(fixture("RESTORE-CONFIRM_PENDING")) shouldBe CouponReply.RetryLater("RETRY CONFIRM_PENDING")
            }

            it("최종 거절은 거절 종류와 결과 코드를 담는다") {
                replyOf(fixture("CONFIRM-AMOUNT_MISMATCH")) shouldBe
                    CouponReply.Rejected(RejectKind.UNPROCESSABLE, "AMOUNT_MISMATCH", "UNPROCESSABLE")
            }

            it("모르는 필드는 무시한다") {
                val body = fixture("CONFIRM-CONFIRMED").replace("{", """{"added":"later",""")

                replyOf(body) shouldBe CouponReply.Done("CONFIRMED", null, null)
            }
        }

        describe("잘못된 결과") {
            val compensated = fixture("RESTORE-COMPENSATED")
            val confirmed = fixture("CONFIRM-CONFIRMED")

            listOf(
                "보상인데 보상 쿠폰 id가 없으면" to compensated.replace(""","compensationCouponId":42""", ""),
                "보상인데 만료 시각이 없으면" to
                    compensated.replace(""","expiresAt":"2026-12-03T03:00:00Z"""", ""),
                "복원 완료인데 복원 결과가 아닌 outcome이면" to
                    fixture("RESTORE-RESTORED").replace("RESTORED", "CONFIRMED"),
            ).forEach { (name, body) ->
                it("$name 거부한다") {
                    shouldThrow<IllegalArgumentException> { replyOf(body) }
                }
            }

            it("보상인데 만료 시각을 읽을 수 없으면 거부한다") {
                shouldThrow<DateTimeParseException> {
                    replyOf(compensated.replace("2026-12-03T03:00:00Z", "내일"))
                }
            }

            listOf(
                "알 수 없는 kind면" to confirmed.replace("\"DONE\"", "\"MAYBE\""),
                "알 수 없는 type이면" to confirmed.replace("\"CONFIRM\"", "\"EXPIRE\""),
                "commandId가 없으면" to confirmed.replace("\"commandId\":101,", ""),
                "schemaVersion이 없으면" to confirmed.replace("\"schemaVersion\":1,", ""),
                "지원하지 않는 schemaVersion이면" to
                    confirmed.replace("\"schemaVersion\":1", "\"schemaVersion\":2"),
                "읽을 수 없는 JSON이면" to "{깨진 JSON",
            ).forEach { (name, body) ->
                it("$name 읽지 못한다") {
                    shouldThrow<JacksonException> { replyOf(body) }
                }
            }
        }
    })
