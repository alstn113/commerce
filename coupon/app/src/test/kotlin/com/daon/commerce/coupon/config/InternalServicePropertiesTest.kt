package com.daon.commerce.coupon.config

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec

class InternalServicePropertiesTest :
    DescribeSpec({
        describe("내부 서비스 토큰 설정") {
            it("비어 있으면 설정을 만들지 못해 기동이 실패한다") {
                shouldThrow<IllegalArgumentException> { InternalServiceProperties(internalServiceToken = " ") }
            }
        }
    })
