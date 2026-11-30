package com.commerce.order.ordering.application

import com.commerce.order.cart.application.CartRepository
import com.commerce.order.cart.application.dto.CartEntry
import com.commerce.order.cart.application.exception.CartLimitExceededException
import com.commerce.order.common.application.PaymentPolicy
import com.commerce.order.ordering.application.dto.OrderLine
import com.commerce.order.ordering.application.dto.PlaceOrderCommand
import com.commerce.order.ordering.application.exception.CartEmptyException
import com.commerce.order.ordering.application.exception.SelectedItemNotInCartException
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

class PlaceOrderServiceTest :
    DescribeSpec({
        val userId = 7L
        val orderId = 100L
        val now = Instant.parse("2026-11-30T01:02:03Z")
        val payLimit = Duration.ofMinutes(15)
        val cartRepository = mockk<CartRepository>(relaxed = true)
        val orderRepository = mockk<OrderRepository>()
        val orderLineHandler = mockk<OrderLineHandler>()
        val placeOrderService = PlaceOrderService(
            cartRepository = cartRepository,
            orderRepository = orderRepository,
            orderLineHandler = orderLineHandler,
            orderExpiryHandler = mockk(relaxed = true),
            paymentPolicy = PaymentPolicy(
                payLimit = payLimit,
                reconcileAfter = Duration.ofMinutes(5),
                manualReviewAfter = Duration.ofHours(1),
            ),
            clock = Clock.fixed(now, ZoneOffset.UTC),
        )

        fun cartHolds(vararg entries: Pair<Long, Int>) {
            every { cartRepository.lockEntries(userId) } returns entries.map { (skuId, quantity) ->
                CartEntry(skuId = skuId, quantity = quantity)
            }
        }

        fun orderOf(vararg skuIds: Long): Long {
            return placeOrderService(PlaceOrderCommand(userId = userId, skuIds = skuIds.toSet()))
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

        describe("장바구니에서 고른 줄로 주문 만들기") {
            it("고른 줄만 재고 확인·확정하고 주문 줄과 금액에 넣는다") {
                cartHolds(1L to 2, 2L to 3, 3L to 1)

                orderOf(1, 3) shouldBe orderId

                val selected = mapOf(1L to 2, 3L to 1)
                verify(exactly = 1) { orderLineHandler.checkAvailable(selected, emptyMap()) }
                verify(exactly = 1) { orderLineHandler.lockAndConfirm(selected, emptyMap()) }
                verify(exactly = 1) {
                    orderRepository.insert(
                        userId = userId,
                        total = 3_000,
                        payDeadline = now.plus(payLimit),
                        lines = match { lines -> lines.map { line -> line.skuId } == listOf(1L, 3L) },
                        now = now,
                    )
                }
                verify(exactly = 1) { orderLineHandler.decreaseStock(match { lines -> lines.size == 2 }) }
            }

            it("고르지 않은 줄은 수량이 한도를 넘어도 주문을 막지 않는다") {
                cartHolds(1L to 301, 2L to 1)

                orderOf(2) shouldBe orderId

                verify(exactly = 1) { orderLineHandler.checkAvailable(mapOf(2L to 1), emptyMap()) }
            }

            it("고른 줄이 한도를 넘으면 거절하고 재고를 건드리지 않는다") {
                cartHolds(1L to 101, 2L to 1)

                shouldThrow<CartLimitExceededException> { orderOf(1, 2) }

                verify(exactly = 0) { orderLineHandler.checkAvailable(any(), any()) }
                verify(exactly = 0) { orderRepository.insert(any(), any(), any(), any(), any()) }
            }

            it("고른 것이 없으면 장바구니를 잠그기 전에 빈 선택으로 거절한다") {
                cartHolds(1L to 1)

                shouldThrow<CartEmptyException> { orderOf() }

                verify(exactly = 0) { cartRepository.lockOwner(any()) }
                verify(exactly = 0) { orderRepository.insert(any(), any(), any(), any(), any()) }
            }

            it("장바구니에 없는 줄이 하나라도 섞이면 아무것도 주문하지 않는다") {
                cartHolds(1L to 1, 2L to 1)

                shouldThrow<SelectedItemNotInCartException> { orderOf(1, 9) }

                verify(exactly = 0) { orderLineHandler.checkAvailable(any(), any()) }
                verify(exactly = 0) { orderRepository.insert(any(), any(), any(), any(), any()) }
            }

            it("장바구니가 비어 있으면 고른 줄이 장바구니에 없다고 거절한다") {
                cartHolds()

                shouldThrow<SelectedItemNotInCartException> { orderOf(1) }
            }
        }
    })
