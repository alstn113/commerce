package com.commerce.order.ordering.application

import com.commerce.order.cart.application.CartRepository
import com.commerce.order.common.application.PaymentPolicy
import com.commerce.order.ordering.application.dto.OrderLine
import com.commerce.order.ordering.application.exception.PriceChangedException
import com.commerce.order.ordering.domain.OrderUnit
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.mockk.clearAllMocks
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.verify
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

class OrderPlacementHandlerTest :
    DescribeSpec({
        val userId = 7L
        val checkoutId = 55L
        val orderId = 100L
        val now = Instant.parse("2026-11-30T01:02:03Z")
        val payLimit = Duration.ofMinutes(15)
        val cartRepository = mockk<CartRepository>(relaxed = true)
        val orderRepository = mockk<OrderRepository>()
        val orderLineHandler = mockk<OrderLineHandler>()
        val orderExpiryHandler = mockk<OrderExpiryHandler>(relaxed = true)
        val orderPlacementHandler = OrderPlacementHandler(
            cartRepository = cartRepository,
            orderRepository = orderRepository,
            orderLineHandler = orderLineHandler,
            orderExpiryHandler = orderExpiryHandler,
            paymentPolicy = PaymentPolicy(
                payLimit = payLimit,
                reconcileAfter = Duration.ofMinutes(5),
                manualReviewAfter = Duration.ofHours(1),
            ),
            clock = Clock.fixed(now, ZoneOffset.UTC),
        )
        val requested = mapOf(1L to 2, 3L to 1)
        val prices = mapOf(1L to 1_000L, 3L to 1_000L)

        fun place(): Long {
            return orderPlacementHandler.place(
                userId = userId,
                checkoutId = checkoutId,
                requested = requested,
                expectedPrices = prices,
            )
        }

        beforeEach {
            clearAllMocks()
            every { orderRepository.lockPendingIds(userId) } returns emptyList()
            every { orderLineHandler.checkAvailable(any(), any()) } just runs
            every { orderLineHandler.lockAndConfirm(any(), any()) } answers {
                firstArg<Map<Long, Int>>().map { (skuId, quantity) ->
                    OrderLine(
                        skuId = skuId,
                        productId = skuId,
                        name = "상품 $skuId",
                        optionSummary = "",
                        price = 1_000,
                        quantity = quantity,
                    )
                }
            }
            every { orderLineHandler.decreaseStock(any()) } just runs
            every { orderRepository.insert(any(), any(), any(), any(), any()) } returns orderId
        }

        describe("주문서의 줄로 주문 만들기") {
            it("요청한 줄만 재고 확인·확정하고 주문서 id를 단 주문과 주문 줄을 만든 뒤 재고를 차감한다") {
                place() shouldBe orderId

                verify(exactly = 1) { cartRepository.lockOwner(userId) }
                verify(exactly = 1) { orderLineHandler.checkAvailable(requested, emptyMap()) }
                verify(exactly = 1) { orderLineHandler.lockAndConfirm(requested, emptyMap()) }
                verify(exactly = 1) {
                    orderRepository.insert(
                        userId = userId,
                        checkoutId = checkoutId,
                        payDeadline = now.plus(payLimit),
                        lines = match { lines -> lines.map { line -> line.skuId } == listOf(1L, 3L) },
                        now = now,
                    )
                }
                verify(exactly = 1) { orderLineHandler.decreaseStock(match { lines -> lines.size == 2 }) }
            }

            it("이전 결제 대기 주문의 수량을 돌아올 재고로 세고 새 주문을 만든 뒤 대체로 만료한다") {
                every { orderRepository.lockPendingIds(userId) } returns listOf(41L)
                every { orderRepository.activeUnits(41L) } returns
                    listOf(
                        OrderUnit(id = 1, itemId = 1, productId = 1, skuId = 1, price = 1_000, paid = 1_000),
                    )

                place()

                verify(exactly = 1) { orderLineHandler.checkAvailable(requested, mapOf(1L to 1)) }
                verify(exactly = 1) { orderExpiryHandler.expire(orderId = 41L, now = now, superseded = true) }
            }

            it("잠근 SKU의 가격이 주문서에 얼린 단가와 다르면 주문도 재고 차감도 없이 PriceChangedException이다") {
                every { orderLineHandler.lockAndConfirm(any(), any()) } returns
                    listOf(
                        OrderLine(
                            skuId = 1,
                            productId = 1,
                            name = "펜",
                            optionSummary = "",
                            price = 1_000,
                            quantity = 2,
                        ),
                        OrderLine(
                            skuId = 3,
                            productId = 3,
                            name = "공책",
                            optionSummary = "",
                            price = 1_500,
                            quantity = 1,
                        ),
                    )

                shouldThrow<PriceChangedException> { place() }

                verify(exactly = 0) { orderRepository.insert(any(), any(), any(), any(), any()) }
                verify(exactly = 0) { orderLineHandler.decreaseStock(any()) }
                verify(exactly = 0) { orderExpiryHandler.expire(any(), any(), any()) }
            }
        }
    })
