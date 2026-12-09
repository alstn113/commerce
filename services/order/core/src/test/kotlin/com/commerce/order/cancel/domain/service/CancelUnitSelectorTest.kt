package com.commerce.order.cancel.domain.service

import com.commerce.order.ordering.domain.OrderItemUnit
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe

class CancelUnitSelectorTest :
    DescribeSpec({
        val skuIdOffset = 1_000L

        fun unit(
            id: Long,
            orderItemId: Long,
            productId: Long,
            price: Long,
            amountAfterDiscount: Long,
        ): OrderItemUnit {
            return OrderItemUnit(
                id = id,
                orderItemId = orderItemId,
                productId = productId,
                skuId = skuIdOffset + productId,
                price = price,
                amountAfterDiscount = amountAfterDiscount,
            )
        }

        val active = listOf(
            unit(id = 1, orderItemId = 10, productId = 100, price = 5_000, amountAfterDiscount = 4_000),
            unit(id = 2, orderItemId = 10, productId = 100, price = 5_000, amountAfterDiscount = 4_000),
            unit(id = 3, orderItemId = 20, productId = 200, price = 3_000, amountAfterDiscount = 3_000),
        )

        describe("취소할 수량 고르기") {
            it("수량을 정하지 않으면 남은 전체를 고른다") {
                CancelUnitSelector.select(active = active, quantities = null) shouldBe active
            }
            it("품목마다 뒤 수량부터 고른다") {
                val chosen = CancelUnitSelector.select(active = active, quantities = mapOf(10L to 1, 20L to 1))
                chosen?.map { unit -> unit.id } shouldBe listOf(2L, 3L)
            }
            it("남은 수량보다 많이 고르면 null이다") {
                CancelUnitSelector.select(active = active, quantities = mapOf(10L to 3)).shouldBeNull()
            }
            it("0 이하를 고르면 null이다") {
                CancelUnitSelector.select(active = active, quantities = mapOf(10L to 0)).shouldBeNull()
            }
            it("없는 품목을 고르면 null이다") {
                CancelUnitSelector.select(active = active, quantities = mapOf(99L to 1)).shouldBeNull()
            }
        }
    })
