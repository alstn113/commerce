package com.commerce.order.payment.domain.service

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import kotlin.random.Random

class DiscountAllocatorTest :
    DescribeSpec({
        describe("부분 취소 안분") {
            it("101원×3 + 1원×1에 50%면 합 152를 나누고 어느 수량도 가격을 넘지 않는다") {
                DiscountAllocator.allocate(
                    prices = listOf(101, 101, 101, 1),
                    discount = 152,
                ) shouldBe listOf(51L, 51L, 50L, 0L)
            }
            it("주문 한도 끝(수량 행 300개, 가격 1억)에서도 곱셈이 넘치지 않고 할인액 전체를 나눈다") {
                val prices = List(300) { 100_000_000L }
                val discount = prices.sum()

                val allocated = DiscountAllocator.allocate(
                    prices = prices,
                    discount = discount,
                )

                allocated shouldBe prices
                DiscountAllocator
                    .allocate(
                        prices = prices,
                        discount = discount - 1,
                    ).sum() shouldBe discount - 1
            }
            it("무작위 1,000건에서 합계는 정확히 할인액이고 각 수량 할인은 0 이상 가격 이하다") {
                val random = Random(42)
                repeat(1_000) {
                    val prices = List(random.nextInt(1, 8)) { random.nextLong(1, 50_000) }
                    val discount = random.nextLong(0, prices.sum() + 1)
                    val allocated = DiscountAllocator.allocate(
                        prices = prices,
                        discount = discount,
                    )
                    allocated.sum() shouldBe discount
                    prices.indices.all { index -> allocated[index] in 0..prices[index] } shouldBe true
                }
            }
        }
    })
