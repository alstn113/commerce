package com.daon.commerce.order.config

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import java.time.Duration

class OrderListPropertiesTest :
    DescribeSpec({
        describe("내 주문 목록 설정") {
            it("값을 주지 않으면 SQL 한 문장당 1초 조회 기한으로 만든다") {
                OrderListProperties().queryTimeout shouldBe Duration.ofSeconds(1)
            }

            it("조회 기한이 1밀리초보다 짧으면 모든 조회가 실패하므로 만들지 못한다") {
                shouldThrow<IllegalArgumentException> { OrderListProperties(queryTimeout = Duration.ZERO) }
                shouldThrow<IllegalArgumentException> { OrderListProperties(queryTimeout = Duration.ofNanos(1)) }
                OrderListProperties(queryTimeout = Duration.ofMillis(1)).queryTimeout shouldBe Duration.ofMillis(1)
            }
        }
    })
