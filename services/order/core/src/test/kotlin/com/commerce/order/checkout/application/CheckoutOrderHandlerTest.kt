package com.commerce.order.checkout.application

import com.commerce.order.checkout.application.dto.PlaceCheckoutOrderCommand
import com.commerce.order.checkout.application.dto.PlacedCheckout
import com.commerce.order.checkout.application.exception.CheckoutAmountMismatchException
import com.commerce.order.checkout.application.exception.CheckoutExpiredException
import com.commerce.order.checkout.application.exception.CheckoutNotFoundException
import com.commerce.order.checkout.domain.Checkout
import com.commerce.order.checkout.domain.CheckoutItem
import com.commerce.order.checkout.domain.CheckoutStatus
import com.commerce.order.ordering.application.OrderPlacementHandler
import com.commerce.order.ordering.application.exception.PriceChangedException
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.mockk.clearAllMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class CheckoutOrderHandlerTest :
    DescribeSpec({
        val userId = 7L
        val checkoutId = 55L
        val orderId = 100L
        val now = Instant.parse("2026-11-30T01:02:03Z")
        val checkoutRepository = mockk<CheckoutRepository>()
        val orderPlacementHandler = mockk<OrderPlacementHandler>()
        val checkoutOrderHandler = CheckoutOrderHandler(
            checkoutRepository = checkoutRepository,
            orderPlacementHandler = orderPlacementHandler,
            clock = Clock.fixed(now, ZoneOffset.UTC),
        )

        fun checkoutOf(
            status: CheckoutStatus = CheckoutStatus.OPEN,
            orderId: Long? = null,
            expiresAt: Instant = now.plusSeconds(600),
            discountAmount: Long = 0,
        ): Checkout {
            return Checkout(
                id = checkoutId,
                userId = userId,
                status = status,
                items = listOf(
                    CheckoutItem(skuId = 1, productName = "펜", optionSummary = "", unitPrice = 1_000, quantity = 2),
                    CheckoutItem(skuId = 3, productName = "공책", optionSummary = "", unitPrice = 1_500, quantity = 1),
                ),
                userCouponId = if (discountAmount > 0) 9 else null,
                discountAmount = discountAmount,
                expiresAt = expiresAt,
                orderId = orderId,
            )
        }

        fun place(expectedAmount: Long = 3_500): PlacedCheckout {
            return checkoutOrderHandler.place(
                PlaceCheckoutOrderCommand(userId = userId, checkoutId = checkoutId, expectedAmount = expectedAmount),
            )
        }

        fun verifyNothingPlaced() {
            verify(exactly = 0) { orderPlacementHandler.place(any(), any(), any(), any()) }
            verify(exactly = 0) { checkoutRepository.markOrdered(any(), any()) }
        }

        beforeEach {
            clearAllMocks()
            every { checkoutRepository.lock(checkoutId, userId) } returns checkoutOf()
            every { checkoutRepository.markOrdered(checkoutId, orderId) } returns true
            every { orderPlacementHandler.place(any(), any(), any(), any()) } returns orderId
        }

        describe("주문서로 주문 만들기") {
            it("얼린 수량과 단가를 주문 생성에 넘기고 주문서를 주문됨으로 표시한다") {
                place() shouldBe PlacedCheckout(orderId = orderId, userCouponId = null)

                verify(exactly = 1) {
                    orderPlacementHandler.place(
                        userId = userId,
                        checkoutId = checkoutId,
                        requestedQuantities = mapOf(1L to 2, 3L to 1),
                        quotedUnitPrices = mapOf(1L to 1_000L, 3L to 1_500L),
                    )
                }
                verify(exactly = 1) { checkoutRepository.markOrdered(checkoutId, orderId) }
            }

            it("주문서에서 고른 쿠폰을 결제 준비로 넘긴다") {
                every { checkoutRepository.lock(checkoutId, userId) } returns checkoutOf(discountAmount = 500)

                place(expectedAmount = 3_000) shouldBe PlacedCheckout(orderId = orderId, userCouponId = 9)
            }

            it("주문 생성이 가격 변경으로 거절되면 주문됨으로 표시하지 않는다") {
                every { orderPlacementHandler.place(any(), any(), any(), any()) } throws PriceChangedException()

                shouldThrow<PriceChangedException> { place() }

                verify(exactly = 0) { checkoutRepository.markOrdered(any(), any()) }
            }
        }

        describe("같은 주문서를 다시 받으면") {
            it("이미 만든 주문을 그대로 돌려주고 재고도 주문도 건드리지 않는다") {
                every { checkoutRepository.lock(checkoutId, userId) } returns
                    checkoutOf(status = CheckoutStatus.ORDERED, orderId = orderId)

                place() shouldBe PlacedCheckout(orderId = orderId, userCouponId = null)

                verifyNothingPlaced()
            }

            it("만료 시각이 지났어도 주문한 주문서는 같은 주문을 돌려준다") {
                every { checkoutRepository.lock(checkoutId, userId) } returns
                    checkoutOf(status = CheckoutStatus.ORDERED, orderId = orderId, expiresAt = now.minusSeconds(1))

                place().orderId shouldBe orderId
            }

            it("금액이 다르면 주문한 주문서도 거절한다") {
                every { checkoutRepository.lock(checkoutId, userId) } returns
                    checkoutOf(status = CheckoutStatus.ORDERED, orderId = orderId)

                shouldThrow<CheckoutAmountMismatchException> { place(expectedAmount = 2_999) }
            }
        }

        describe("주문하지 못하는 주문서") {
            it("없거나 남의 것이면 CheckoutNotFoundException이다") {
                every { checkoutRepository.lock(checkoutId, userId) } returns null

                shouldThrow<CheckoutNotFoundException> { place() }
            }

            it("만료됐으면 재고를 건드리지 않고 CheckoutExpiredException이다") {
                every { checkoutRepository.lock(checkoutId, userId) } returns checkoutOf(expiresAt = now)

                shouldThrow<CheckoutExpiredException> { place() }

                verifyNothingPlaced()
            }

            it("클라이언트가 본 금액이 주문서의 결제 금액과 다르면 재고를 건드리지 않고 거절한다") {
                shouldThrow<CheckoutAmountMismatchException> { place(expectedAmount = 2_000) }

                verifyNothingPlaced()
            }
        }
    })
