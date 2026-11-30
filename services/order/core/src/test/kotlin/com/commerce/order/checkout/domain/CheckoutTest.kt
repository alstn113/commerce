package com.commerce.order.checkout.domain

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import java.time.Instant

class CheckoutTest :
    DescribeSpec({
        val expiresAt = Instant.parse("2026-11-30T01:30:00Z")

        fun checkoutOf(status: CheckoutStatus = CheckoutStatus.OPEN, discountAmount: Long = 0): Checkout {
            return Checkout(
                id = 1,
                userId = 7,
                status = status,
                items = listOf(
                    CheckoutItem(skuId = 1, productName = "펜", optionSummary = "", unitPrice = 1_500, quantity = 2),
                    CheckoutItem(skuId = 2, productName = "공책", optionSummary = "", unitPrice = 4_000, quantity = 1),
                ),
                userCouponId = if (discountAmount > 0) 9 else null,
                discountAmount = discountAmount,
                expiresAt = expiresAt,
                orderId = null,
            )
        }

        describe("금액") {
            it("총액은 품목별 단가 곱하기 수량의 합이고 결제 금액은 거기서 할인을 뺀 값이다") {
                val checkout = checkoutOf(discountAmount = 1_000)

                checkout.totalAmount shouldBe 7_000
                checkout.payAmount shouldBe 6_000
            }
        }

        describe("유효 시간") {
            it("만료 시각이 되면 더 이상 열려 있지 않다") {
                val checkout = checkoutOf()

                checkout.isOpenAt(expiresAt.minusSeconds(1)) shouldBe true
                checkout.isOpenAt(expiresAt) shouldBe false
            }

            it("주문한 주문서는 시간이 지나도 EXPIRED로 보이지 않는다") {
                checkoutOf(CheckoutStatus.ORDERED).statusAt(expiresAt.plusSeconds(1)) shouldBe "ORDERED"
                checkoutOf().statusAt(expiresAt.plusSeconds(1)) shouldBe "EXPIRED"
                checkoutOf().statusAt(expiresAt.minusSeconds(1)) shouldBe "OPEN"
            }
        }
    })
