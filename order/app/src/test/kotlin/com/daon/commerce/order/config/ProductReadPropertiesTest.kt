package com.daon.commerce.order.config

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import java.time.Duration

class ProductReadPropertiesTest :
    DescribeSpec({
        describe("상품 읽기 설정") {
            it("값을 주지 않으면 기본 한도로 만든다") {
                val properties = ProductReadProperties()

                properties.lookupConcurrency shouldBe 32
                properties.scanConcurrency shouldBe 1
                properties.searchConcurrency shouldBe 8
                properties.queryTimeout shouldBe Duration.ofSeconds(3)
            }

            it("동시 실행 수나 기한이 0 이하이면 모든 요청이 거절되므로 만들지 못한다") {
                shouldThrow<IllegalArgumentException> { ProductReadProperties(lookupConcurrency = 0) }
                shouldThrow<IllegalArgumentException> { ProductReadProperties(scanConcurrency = 0) }
                shouldThrow<IllegalArgumentException> { ProductReadProperties(searchConcurrency = 0) }
                shouldThrow<IllegalArgumentException> { ProductReadProperties(queryTimeout = Duration.ZERO) }
            }
        }
    })
