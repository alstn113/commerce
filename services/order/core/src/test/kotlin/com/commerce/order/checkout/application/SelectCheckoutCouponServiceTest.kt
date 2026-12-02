package com.commerce.order.checkout.application

import com.commerce.order.checkout.application.dto.CheckoutResult
import com.commerce.order.checkout.application.dto.SelectCheckoutCouponCommand
import com.commerce.order.checkout.application.exception.CheckoutAlreadyOrderedException
import com.commerce.order.checkout.application.exception.CheckoutCouponUnavailableException
import com.commerce.order.checkout.application.exception.CheckoutExpiredException
import com.commerce.order.checkout.application.exception.CheckoutNotFoundException
import com.commerce.order.checkout.application.exception.CouponNotApplicableException
import com.commerce.order.checkout.domain.Checkout
import com.commerce.order.checkout.domain.CheckoutItem
import com.commerce.order.checkout.domain.CheckoutStatus
import com.commerce.order.outbox.domain.ApplicableCoupon
import com.commerce.order.outbox.domain.DiscountCalculation
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.mockk.clearAllMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.time.Clock
import java.time.Instant

class SelectCheckoutCouponServiceTest :
    DescribeSpec({
        val userId = 7L
        val checkoutId = 55L
        val now = Instant.parse("2026-11-30T01:02:03Z")
        val checkoutRepository = mockk<CheckoutRepository>()
        val checkoutViewHandler = mockk<CheckoutViewHandler>()
        val result = mockk<CheckoutResult>()
        val clock = mockk<Clock>()
        val selectCheckoutCouponService = SelectCheckoutCouponService(
            checkoutRepository = checkoutRepository,
            checkoutViewHandler = checkoutViewHandler,
            clock = clock,
        )

        fun checkoutOf(
            status: CheckoutStatus = CheckoutStatus.OPEN,
            expiresAt: Instant = now.plusSeconds(60),
        ): Checkout {
            return Checkout(
                id = checkoutId,
                userId = userId,
                status = status,
                items = listOf(
                    CheckoutItem(skuId = 1, productName = "펜", optionSummary = "", unitPrice = 10_000, quantity = 2),
                ),
                userCouponId = null,
                discountAmount = 0,
                expiresAt = expiresAt,
                orderId = null,
            )
        }

        fun couponOf(userCouponId: Long, discountAmount: Long): ApplicableCoupon {
            return ApplicableCoupon(
                userCouponId = userCouponId,
                name = "쿠폰 $userCouponId",
                discountType = "FIXED",
                discountValue = discountAmount,
                maxDiscount = null,
                minOrderAmount = 0,
                expiresAt = now.plusSeconds(3_600),
                discountAmount = discountAmount,
            )
        }

        fun select(userCouponId: Long?): CheckoutResult {
            return selectCheckoutCouponService(
                SelectCheckoutCouponCommand(userId = userId, checkoutId = checkoutId, userCouponId = userCouponId),
            )
        }

        beforeEach {
            clearAllMocks()
            every { clock.instant() } returns now
            every { checkoutRepository.find(checkoutId, userId) } returns checkoutOf()
            every { checkoutRepository.selectCoupon(any(), any(), any(), any(), any()) } returns true
            every { checkoutViewHandler.view(any(), any()) } returns result
        }

        describe("쿠폰 고르기") {
            it("쿠폰 서비스가 계산한 할인액을 주문서에 저장하고 같은 계산 결과로 주문서를 그린다") {
                val calculation = DiscountCalculation.Calculated(listOf(couponOf(9, 3_000), couponOf(10, 500)))
                every { checkoutViewHandler.calculate(any()) } returns calculation

                select(9) shouldBe result

                verify {
                    checkoutRepository.selectCoupon(
                        checkoutId = checkoutId,
                        userId = userId,
                        userCouponId = 9,
                        discountAmount = 3_000,
                        now = now,
                    )
                    checkoutViewHandler.view(
                        match { updated -> updated.userCouponId == 9L && updated.payAmount == 17_000L },
                        calculation,
                    )
                }
            }

            it("null이면 쿠폰 서비스가 죽어 있어도 쿠폰을 빼고 할인액을 0으로 되돌린다") {
                every { checkoutViewHandler.calculate(any()) } returns DiscountCalculation.Unavailable

                select(null) shouldBe result

                verify {
                    checkoutRepository.selectCoupon(
                        checkoutId = checkoutId,
                        userId = userId,
                        userCouponId = null,
                        discountAmount = 0,
                        now = now,
                    )
                }
            }

            it("목록에 없는 쿠폰이나 주문서 금액 전체를 깎는 쿠폰은 쓸 수 없다") {
                every { checkoutViewHandler.calculate(any()) } returns
                    DiscountCalculation.Calculated(listOf(couponOf(9, 3_000), couponOf(10, 20_000)))

                shouldThrow<CouponNotApplicableException> { select(77) }
                shouldThrow<CouponNotApplicableException> { select(10) }

                verify(exactly = 0) { checkoutRepository.selectCoupon(any(), any(), any(), any(), any()) }
            }

            it("쿠폰 서비스를 쓸 수 없을 때 쿠폰을 고르면 CheckoutCouponUnavailableException이다") {
                every { checkoutViewHandler.calculate(any()) } returns DiscountCalculation.Unavailable

                shouldThrow<CheckoutCouponUnavailableException> { select(9) }
            }
        }

        describe("열려 있지 않은 주문서") {
            it("없거나 남의 것이면 CheckoutNotFoundException이다") {
                every { checkoutRepository.find(checkoutId, userId) } returns null

                shouldThrow<CheckoutNotFoundException> { select(null) }
            }

            it("이미 주문했으면 CheckoutAlreadyOrderedException이고 만료됐으면 CheckoutExpiredException이다") {
                every { checkoutRepository.find(checkoutId, userId) } returns checkoutOf(CheckoutStatus.ORDERED)
                shouldThrow<CheckoutAlreadyOrderedException> { select(null) }

                every { checkoutRepository.find(checkoutId, userId) } returns checkoutOf(expiresAt = now)
                shouldThrow<CheckoutExpiredException> { select(null) }
            }

            it("할인 계산 중 주문서가 만료되면 갱신할 때의 시각으로 거절한다") {
                val expiresAt = now.plusSeconds(60)
                every { checkoutViewHandler.calculate(any()) } answers {
                    every { clock.instant() } returns expiresAt
                    DiscountCalculation.Calculated(listOf(couponOf(9, 3_000)))
                }
                every { checkoutRepository.selectCoupon(checkoutId, userId, 9L, 3_000L, expiresAt) } returns false

                shouldThrow<CheckoutExpiredException> { select(9) }
            }

            it("저장하는 사이 주문되거나 만료되면 다시 읽어 그 이유로 거절한다") {
                every { checkoutViewHandler.calculate(any()) } returns DiscountCalculation.Calculated(emptyList())
                every { checkoutRepository.selectCoupon(any(), any(), any(), any(), any()) } returns false
                every { checkoutRepository.find(checkoutId, userId) } returnsMany
                    listOf(checkoutOf(), checkoutOf(CheckoutStatus.ORDERED))

                shouldThrow<CheckoutAlreadyOrderedException> { select(null) }
            }
        }
    })
