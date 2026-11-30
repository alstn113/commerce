package com.daon.commerce.coupon.usage.infra.persistence

import com.daon.commerce.coupon.usage.application.dto.UsageOutcome
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe

class CommandLogPersistenceAdapterTest :
    DescribeSpec({
        describe("명령 기록의 response_status") {
            it("응답 상태 숫자는 성공 200, 금액 불일치 422") {
                val outcomes =
                    listOf(
                        UsageOutcome.RESERVED,
                        UsageOutcome.CONFIRMED,
                        UsageOutcome.AMOUNT_MISMATCH,
                        UsageOutcome.RELEASED,
                        UsageOutcome.RESTORED,
                        UsageOutcome.NOT_RESTORED,
                        UsageOutcome.COMPENSATED,
                    )
                val statuses = outcomes.map { outcome -> CommandLogPersistenceAdapter.recordedStatusOf(outcome) }
                statuses shouldBe listOf(200, 200, 422, 200, 200, 200, 200)
            }
        }
    })
