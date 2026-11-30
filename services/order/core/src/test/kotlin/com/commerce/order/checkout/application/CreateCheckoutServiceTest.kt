package com.commerce.order.checkout.application

import com.commerce.order.cart.application.CartRepository
import com.commerce.order.cart.application.dto.CartLine
import com.commerce.order.cart.application.exception.CartLimitExceededException
import com.commerce.order.cart.domain.CartUnavailableReason
import com.commerce.order.checkout.application.dto.CheckoutResult
import com.commerce.order.checkout.application.dto.CreateCheckoutCommand
import com.commerce.order.checkout.domain.CheckoutItem
import com.commerce.order.ordering.application.exception.CartEmptyException
import com.commerce.order.ordering.application.exception.SelectedItemNotInCartException
import com.commerce.order.product.application.exception.SkuUnavailableException
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.mockk.clearAllMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

class CreateCheckoutServiceTest :
    DescribeSpec({
        val userId = 7L
        val now = Instant.parse("2026-11-30T01:02:03Z")
        val cartRepository = mockk<CartRepository>()
        val checkoutRepository = mockk<CheckoutRepository>()
        val checkoutViewHandler = mockk<CheckoutViewHandler>()
        val result = mockk<CheckoutResult>()
        val createCheckoutService = CreateCheckoutService(
            cartRepository = cartRepository,
            checkoutRepository = checkoutRepository,
            checkoutViewHandler = checkoutViewHandler,
            checkoutPolicy = CheckoutPolicy(ttl = Duration.ofMinutes(30)),
            clock = Clock.fixed(now, ZoneOffset.UTC),
        )

        fun lineOf(skuId: Long, quantity: Int = 1, reason: CartUnavailableReason? = null): CartLine {
            return CartLine(
                skuId = skuId,
                productId = skuId + 100,
                name = "상품 $skuId",
                optionSummary = "색상: 빨강",
                price = 1_000 * skuId,
                quantity = quantity,
                unavailableReason = reason,
            )
        }

        fun cartHolds(vararg lines: CartLine) {
            every { cartRepository.lines(userId) } returns lines.toList()
        }

        fun checkoutOf(vararg skuIds: Long): CheckoutResult {
            return createCheckoutService(CreateCheckoutCommand(userId = userId, skuIds = skuIds.toSet()))
        }

        beforeEach {
            clearAllMocks()
            every { checkoutRepository.insert(any(), any(), any(), any()) } returns 55
            every { checkoutViewHandler.calculate(any()) } returns mockk()
            every { checkoutViewHandler.view(any(), any()) } returns result
        }

        describe("주문서 만들기") {
            it("고른 줄의 품목·단가·수량만 얼리고 만료 시각은 유효 시간 뒤다") {
                cartHolds(lineOf(1, quantity = 2), lineOf(2), lineOf(3))
                val items = slot<List<CheckoutItem>>()
                every {
                    checkoutRepository.insert(userId = userId, items = capture(items), expiresAt = any(), now = now)
                } returns 55

                checkoutOf(1, 3) shouldBe result

                items.captured shouldBe listOf(
                    CheckoutItem(
                        skuId = 1,
                        productName = "상품 1",
                        optionSummary = "색상: 빨강",
                        unitPrice = 1_000,
                        quantity = 2,
                    ),
                    CheckoutItem(
                        skuId = 3,
                        productName = "상품 3",
                        optionSummary = "색상: 빨강",
                        unitPrice = 3_000,
                        quantity = 1,
                    ),
                )
                verify {
                    checkoutRepository.insert(
                        userId = userId,
                        items = any(),
                        expiresAt = now.plus(Duration.ofMinutes(30)),
                        now = now,
                    )
                }
            }

            it("고른 줄이 없으면 장바구니를 읽지 않고 CartEmptyException이다") {
                shouldThrow<CartEmptyException> { checkoutOf() }

                verify(exactly = 0) { cartRepository.lines(any()) }
            }

            it("장바구니에 없는 SKU가 섞이면 아무것도 저장하지 않는다") {
                cartHolds(lineOf(1))

                shouldThrow<SelectedItemNotInCartException> { checkoutOf(1, 2) }

                verify(exactly = 0) { checkoutRepository.insert(any(), any(), any(), any()) }
            }

            it("고른 줄의 수량이 한도를 넘으면 거절한다") {
                cartHolds(lineOf(1, quantity = 101))

                shouldThrow<CartLimitExceededException> { checkoutOf(1) }
            }

            it("판매 중이 아닌 줄은 거절하지만 재고가 모자란 줄은 결제하기에서 판정하므로 받는다") {
                cartHolds(
                    lineOf(1, reason = CartUnavailableReason.SKU_SUSPENDED),
                    lineOf(2, reason = CartUnavailableReason.OUT_OF_STOCK),
                )

                shouldThrow<SkuUnavailableException> { checkoutOf(1) }
                checkoutOf(2) shouldBe result
            }
        }
    })
