package com.daon.commerce.coupon.common.domain

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe

class DiscountPolicyTest :
    DescribeSpec({
        fun policyOf(
            type: String,
            value: Long,
            maxDiscount: Long? = null,
            minOrderAmount: Long = 0,
        ): DiscountPolicy {
            return DiscountPolicy(
                type = type,
                value = value,
                maxDiscount = maxDiscount,
                minOrderAmount = minOrderAmount,
            )
        }

        describe("할인액") {
            it("정액은 주문 금액을 넘지 않는다") {
                policyOf(type = "FIXED", value = 5_000).discountFor(3_000) shouldBe 3_000
            }
            it("정률 100%여도 주문 금액을 넘지 않는다") {
                policyOf(type = "RATE", value = 100).discountFor(10_000) shouldBe 10_000
            }
            it("정률은 내림하고 최대 할인에서 멈춘다") {
                policyOf(type = "RATE", value = 10).discountFor(12_345) shouldBe 1_234
                policyOf(type = "RATE", value = 10, maxDiscount = 5_000).discountFor(100_000) shouldBe 5_000
            }
            it("최소 주문 금액은 이상이면 통과한다") {
                policyOf(type = "FIXED", value = 1, minOrderAmount = 10_000).meetsMinimum(10_000) shouldBe true
                policyOf(type = "FIXED", value = 1, minOrderAmount = 10_000).meetsMinimum(9_999) shouldBe false
            }
        }
        describe("잘못된 정책은 만들지 않는다") {
            it("정률 100% 초과") {
                shouldThrow<IllegalArgumentException> {
                    policyOf(type = "RATE", value = 150)
                }
            }
            it("할인 0 이하") {
                shouldThrow<IllegalArgumentException> {
                    policyOf(type = "FIXED", value = 0)
                }
            }
            it("모르는 종류") {
                shouldThrow<IllegalArgumentException> {
                    policyOf(type = "BOGO", value = 1)
                }
            }
        }
    })
