package com.commerce.order.ordering.domain

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import java.time.Instant

class OrderTest :
    DescribeSpec({
        val deadline = Instant.parse("2026-11-26T03:15:00Z")

        fun order(status: OrderStatus): Order {
            return Order(
                id = 1,
                userId = 7,
                status = status,
                total = 10_000,
                amountAfterDiscount = 10_000,
                paymentStartDeadline = deadline,
            )
        }

        describe("결제할 수 있는 주문") {
            it("PENDING만 결제할 수 있다") {
                OrderStatus.entries.filter { status -> order(status).isPayable } shouldBe listOf(OrderStatus.PENDING)
            }
        }
        describe("결제 기한") {
            it("기한 전이면 만료가 아니다") {
                order(OrderStatus.PENDING).hasPaymentStartDeadlineElapsed(deadline.minusMillis(1)) shouldBe false
            }
            it("기한 시각이 되면 만료다") {
                order(OrderStatus.PENDING).hasPaymentStartDeadlineElapsed(deadline) shouldBe true
            }
        }
    })
