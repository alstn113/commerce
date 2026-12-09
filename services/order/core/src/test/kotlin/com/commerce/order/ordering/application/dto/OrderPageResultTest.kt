package com.commerce.order.ordering.application.dto

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import java.time.Instant

class OrderPageResultTest :
    DescribeSpec({
        fun itemOf(orderId: Long): OrderListItemResult {
            return OrderListItemResult(
                orderId = orderId,
                status = "PENDING",
                totalAmount = 1_000,
                discountAmount = 0,
                amountAfterDiscount = 1_000,
                canceledAmount = 0,
                canceledUnitCount = 0,
                lineItemCount = 1,
                representativeName = "상품",
                createdAt = Instant.parse("2026-11-28T01:02:03Z"),
            )
        }

        describe("내 주문 목록의 쪽 만들기") {
            it("찾은 행이 size와 같으면 다음 커서가 없다") {
                val page = OrderPageResult.from(
                    found = listOf(itemOf(9), itemOf(8)),
                    size = 2,
                )

                page.items.map { item -> item.orderId } shouldBe listOf(9L, 8L)
                page.nextCursor shouldBe null
            }

            it("찾은 행이 size보다 하나 많으면 마지막으로 반환한 주문 ID가 다음 커서다") {
                val page = OrderPageResult.from(
                    found = listOf(itemOf(9), itemOf(8), itemOf(7)),
                    size = 2,
                )

                page.items.map { item -> item.orderId } shouldBe listOf(9L, 8L)
                page.nextCursor shouldBe 8L
            }

            it("찾은 행이 없으면 빈 목록과 null이다") {
                val page = OrderPageResult.from(
                    found = emptyList(),
                    size = 20,
                )

                page.items shouldBe emptyList()
                page.nextCursor shouldBe null
            }
        }
    })
