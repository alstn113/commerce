package com.daon.commerce.user.domain

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe

class EmailTest :
    DescribeSpec({
        describe("이메일") {
            it("앞뒤 공백을 지우고 소문자로 맞춰 같은 주소를 하나로 본다") {
                Email.of("  Buyer@Example.COM ") shouldBe Email.of("buyer@example.com")
                Email.of("  Buyer@Example.COM ").value shouldBe "buyer@example.com"
            }
        }
    })
