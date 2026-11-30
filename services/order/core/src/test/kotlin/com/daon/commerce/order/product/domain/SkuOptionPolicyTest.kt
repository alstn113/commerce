package com.daon.commerce.order.product.domain

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe

class SkuOptionPolicyTest :
    DescribeSpec({
        describe("옵션 축 이름") {
            it("정규화한 뒤 비어 있지 않고 20자 이하이며 두 개까지만 받는다") {
                SkuOptionPolicy.isValidAxisNames(emptyList()) shouldBe true
                SkuOptionPolicy.isValidAxisNames(listOf("색상", "가".repeat(20))) shouldBe true
                SkuOptionPolicy.isValidAxisNames(listOf("색상", "사이즈", "소재")) shouldBe false
                SkuOptionPolicy.isValidAxisNames(listOf("")) shouldBe false
                SkuOptionPolicy.isValidAxisNames(listOf("가".repeat(21))) shouldBe false
            }

            it("공백뿐인 이름은 정규화하면 비어 있어 받지 않는다") {
                SkuOptionPolicy.isValidAxisNames(
                    listOf(" ", "색상").map { name ->
                        SkuOptionPolicy.normalize(name)
                    },
                ) shouldBe
                    false
            }
        }
    })
