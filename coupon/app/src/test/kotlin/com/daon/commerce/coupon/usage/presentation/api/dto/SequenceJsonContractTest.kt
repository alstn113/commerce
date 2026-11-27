package com.daon.commerce.coupon.usage.presentation.api.dto

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import tools.jackson.module.kotlin.jacksonObjectMapper

class SequenceJsonContractTest :
    DescribeSpec({
        val objectMapper = jacksonObjectMapper()

        describe("명령 순번은 JSON에서 seq라는 이름 그대로다") {
            it("요청 본문의 seq를 읽는다") {
                val request =
                    objectMapper.readValue(
                        """{"discountAmount":3000,"seq":2}""",
                        ConfirmUsageRequest::class.java,
                    )
                request.sequence shouldBe 2
            }
            it("명령 기록 응답에 seq로 쓴다") {
                val response = CommandLogRecordResponse(sequence = 1, command = "reserve", status = 200)
                val json = objectMapper.readTree(objectMapper.writeValueAsString(response))
                json.has("seq") shouldBe true
                json.has("sequence") shouldBe false
            }
        }
    })
