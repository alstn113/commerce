package com.daon.commerce.coupon.usage.presentation.api

import com.daon.commerce.coupon.usage.application.dto.UsageOutcome
import com.daon.commerce.coupon.usage.infra.kafka.dto.UsageResultKind
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import org.springframework.http.HttpStatus

class UsageResultKindTest :
    DescribeSpec({
        val kindOfStatus =
            mapOf(
                HttpStatus.OK to UsageResultKind.DONE,
                HttpStatus.TOO_EARLY to UsageResultKind.RETRY,
                HttpStatus.BAD_REQUEST to UsageResultKind.BAD_REQUEST,
                HttpStatus.NOT_FOUND to UsageResultKind.NOT_FOUND,
                HttpStatus.CONFLICT to UsageResultKind.CONFLICT,
                HttpStatus.UNPROCESSABLE_CONTENT to UsageResultKind.UNPROCESSABLE,
            )

        describe("결과 kind는 HTTP 응답 상태와 같은 뜻이다") {
            UsageOutcome.entries.forEach { outcome ->
                it("$outcome") {
                    val kind = UsageResultKind.of(outcome)
                    kind shouldBe kindOfStatus.getValue(httpStatusOf(outcome))
                    (kind == UsageResultKind.DONE) shouldBe !outcome.failure
                }
            }

            it("kind마다 맞는 outcome이 하나 이상 있다") {
                UsageOutcome.entries.map { outcome -> UsageResultKind.of(outcome) }.toSet() shouldBe
                    UsageResultKind.entries.toSet()
            }
        }
    })
