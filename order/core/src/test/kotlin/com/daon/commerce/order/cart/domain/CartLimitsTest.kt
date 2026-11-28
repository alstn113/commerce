package com.daon.commerce.order.cart.domain

import com.daon.commerce.order.ordering.application.OrderEventRecorder
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe

class CartLimitsTest :
    DescribeSpec({
        describe("장바구니 한도") {
            it("줄 50개·줄당 100개·전체 300개까지 허용하고 하나라도 넘으면 거절한다") {
                CartLimits.isWithin(List(50) { 6 }) shouldBe true
                CartLimits.isWithin(List(51) { 1 }) shouldBe false
                CartLimits.isWithin(listOf(100, 100, 100)) shouldBe true
                CartLimits.isWithin(listOf(101)) shouldBe false
                CartLimits.isWithin(listOf(100, 100, 100, 1)) shouldBe false
                CartLimits.isWithin(emptyList()) shouldBe true
            }

            it("주문 사건의 상품별 항목 수 한도 안에 한 주문의 줄 수가 들어간다") {
                (CartLimits.MAX_LINES <= OrderEventRecorder.MAX_ITEMS) shouldBe true
            }
        }
    })
