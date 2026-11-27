package commerce.coupon.usage.infra.persistence.dto

import commerce.coupon.usage.application.dto.UsageCommandResult
import commerce.coupon.usage.application.dto.UsageOutcome
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import tools.jackson.databind.JsonNode
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.time.Instant

class StoredUsageReplyBodyTest :
    DescribeSpec({
        val objectMapper = jacksonObjectMapper()

        fun read(body: String): UsageCommandResult {
            return objectMapper.readValue(body, StoredUsageReplyBody::class.java).toResult()
        }

        fun write(result: UsageCommandResult): JsonNode {
            return objectMapper.readTree(objectMapper.writeValueAsString(StoredUsageReplyBody.from(result)))
        }

        describe("명령 기록 본문은 예전 Map 형식 그대로 읽고 쓴다") {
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
            it("응답 상태 숫자는 성공 200, 금액 불일치 422") {
                val statuses = stored.map { (_, result) -> StoredUsageReplyBody.responseStatusOf(result.outcome) }
                statuses shouldBe listOf(200, 200, 422, 200, 200, 200, 200, 200)
            }
        }
    })
