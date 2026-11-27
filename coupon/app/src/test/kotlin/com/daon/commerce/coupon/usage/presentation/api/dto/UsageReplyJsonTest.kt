package com.daon.commerce.coupon.usage.presentation.api.dto

import com.daon.commerce.coupon.config.CouponConfig
import com.daon.commerce.coupon.usage.application.dto.UsageCommandResult
import com.daon.commerce.coupon.usage.application.dto.UsageOutcome
import com.daon.commerce.coupon.usage.application.dto.UsageReply
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import tools.jackson.databind.JsonNode
import tools.jackson.module.kotlin.jacksonMapperBuilder
import java.time.Instant

class UsageReplyJsonTest :
    DescribeSpec({
        val builder = jacksonMapperBuilder()
        CouponConfig().usageReplyJsonCustomizer().customize(builder)
        val objectMapper = builder.build()

        fun read(body: String): UsageCommandResult {
            return objectMapper.readValue(body, UsageReply::class.java).toResult()
        }

        fun write(result: UsageCommandResult): JsonNode {
            return objectMapper.readTree(objectMapper.writeValueAsString(UsageReply.from(result)))
        }

        describe("명령 기록 본문과 응답 본문은 예전 Map 형식 그대로 읽고 쓴다") {
            val expiresAt = Instant.parse("2026-12-03T00:00:00Z")
            val stored =
                listOf(
                    """{"usageId":"a_1","discountAmount":3000}""" to
                        UsageCommandResult(UsageOutcome.RESERVED, usageId = "a_1", discountAmount = 3000),
                    """{"status":"CONFIRMED"}""" to UsageCommandResult(UsageOutcome.CONFIRMED),
                    """{"code":"AMOUNT_MISMATCH","reservedDiscount":3000}""" to
                        UsageCommandResult(UsageOutcome.AMOUNT_MISMATCH, reservedDiscount = 3000),
                    """{"result":"RELEASED"}""" to UsageCommandResult(UsageOutcome.RELEASED),
                    """{"result":"RELEASED","tombstone":true}""" to
                        UsageCommandResult(UsageOutcome.RELEASED, tombstone = true),
                    """{"result":"RESTORED"}""" to UsageCommandResult(UsageOutcome.RESTORED),
                    """{"result":"NOT_RESTORED"}""" to UsageCommandResult(UsageOutcome.NOT_RESTORED),
                    """{"result":"COMPENSATED","compensationCouponId":9,"expiresAt":"2026-12-03T00:00:00Z"}""" to
                        UsageCommandResult(UsageOutcome.COMPENSATED, compensationCouponId = 9, expiresAt = expiresAt),
                )
            stored.forEach { (body, result) ->
                it(body) {
                    read(body) shouldBe result
                    write(result) shouldBe objectMapper.readTree(body)
                }
            }
            it("재생한 응답에만 replayed를 붙인다") {
                write(UsageCommandResult(UsageOutcome.CONFIRMED, replayed = true)) shouldBe
                    objectMapper.readTree("""{"status":"CONFIRMED","replayed":true}""")
            }
            it("실패 응답은 code와 붙은 값만 쓴다") {
                write(UsageCommandResult(UsageOutcome.COUPON_HELD, holderAttemptId = "b")) shouldBe
                    objectMapper.readTree("""{"code":"COUPON_HELD","holderAttemptId":"b"}""")
            }
        }
    })
