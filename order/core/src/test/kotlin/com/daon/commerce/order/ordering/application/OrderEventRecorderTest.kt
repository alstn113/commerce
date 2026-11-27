package com.daon.commerce.order.ordering.application

import com.daon.commerce.order.outbox.application.port.OrderEventRepository
import com.daon.commerce.order.outbox.domain.event.OrderEventItem
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.mockk.mockk
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class OrderEventRecorderTest :
    DescribeSpec({
        val orderEventRecorder = OrderEventRecorder(
            orderEventRepository = mockk<OrderEventRepository>(relaxed = true),
            clock = Clock.fixed(Instant.parse("2026-11-26T00:00:00Z"), ZoneOffset.UTC),
        )

        describe("사건에 싣는 품목") {
            it("상품 ID 오름차순으로 상품마다 한 줄씩 만든다") {
                orderEventRecorder.itemsOf(
                    orderId = 1,
                    quantities = mapOf(205L to 1, 101L to 2),
                ) shouldBe listOf(
                    OrderEventItem(productId = 101, quantity = 2),
                    OrderEventItem(productId = 205, quantity = 1),
                )
            }

            it("한도까지는 싣는다") {
                val quantities = (1L..OrderEventRecorder.MAX_ITEMS).associateWith { 1 }

                orderEventRecorder.itemsOf(orderId = 1, quantities = quantities)?.size shouldBe
                    OrderEventRecorder.MAX_ITEMS
            }

            it("한도를 넘으면 품목을 싣지 않고 모름으로 둔다") {
                val quantities = (1L..OrderEventRecorder.MAX_ITEMS + 1).associateWith { 1 }

                orderEventRecorder.itemsOf(orderId = 1, quantities = quantities) shouldBe null
            }
        }
    })
