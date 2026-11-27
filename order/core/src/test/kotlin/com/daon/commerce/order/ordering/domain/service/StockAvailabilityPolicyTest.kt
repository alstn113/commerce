package com.daon.commerce.order.ordering.domain.service

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe

class StockAvailabilityPolicyTest :
    DescribeSpec({
        describe("잠그기 전 재고 거르기") {
            it("재고가 요청 수량과 같으면 주문할 수 있다") {
                StockAvailabilityPolicy.canFulfill(
                    requested = mapOf(1L to 3),
                    stock = mapOf(1L to 3),
                    returning = emptyMap(),
                ) shouldBe true
            }
            it("재고가 하나라도 모자라면 주문할 수 없다") {
                StockAvailabilityPolicy.canFulfill(
                    requested = mapOf(1L to 1, 2L to 2),
                    stock = mapOf(1L to 5, 2L to 1),
                    returning = emptyMap(),
                ) shouldBe false
            }
            it("이전 대기 주문이 돌려줄 수량을 재고에 더해 판단한다") {
                StockAvailabilityPolicy.canFulfill(
                    requested = mapOf(1L to 2),
                    stock = mapOf(1L to 0),
                    returning = mapOf(1L to 2),
                ) shouldBe true
            }
            it("재고를 읽지 못한 상품은 재고 0으로 본다") {
                StockAvailabilityPolicy.canFulfill(
                    requested = mapOf(9L to 1),
                    stock = emptyMap(),
                    returning = emptyMap(),
                ) shouldBe false
            }
        }
    })
