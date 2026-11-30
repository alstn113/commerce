package com.daon.commerce.coupon.usage.domain

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe

class CouponUsageTest :
    DescribeSpec({
        describe("usageId") {
            it("규칙대로 쓴 ID만 푼다") {
                parseUsageId("a-b_12") shouldBe ("a-b" to 12L)
                parseUsageId("a_012") shouldBe null
                parseUsageId("a_x") shouldBe null
            }
        }
    })
