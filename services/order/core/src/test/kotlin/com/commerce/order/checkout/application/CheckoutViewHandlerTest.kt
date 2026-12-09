package com.commerce.order.checkout.application

import com.commerce.order.checkout.domain.Checkout
import com.commerce.order.checkout.domain.CheckoutItem
import com.commerce.order.checkout.domain.CheckoutStatus
import com.commerce.order.outbox.application.CouponGateway
import com.commerce.order.outbox.domain.ApplicableCoupon
import com.commerce.order.outbox.domain.DiscountCalculation
import com.commerce.order.product.application.SkuRepository
import com.commerce.order.product.domain.ProductStatus
import com.commerce.order.product.domain.Sku
import com.commerce.order.product.domain.SkuStatus
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.mockk.clearAllMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class CheckoutViewHandlerTest :
    DescribeSpec({
        val now = Instant.parse("2026-11-30T01:02:03Z")
        val skuRepository = mockk<SkuRepository>()
        val couponGateway = mockk<CouponGateway>()
        val checkoutViewHandler = CheckoutViewHandler(
            skuRepository = skuRepository,
            couponGateway = couponGateway,
            clock = Clock.fixed(now, ZoneOffset.UTC),
        )

        fun checkoutOf(
            status: CheckoutStatus = CheckoutStatus.OPEN,
            userCouponId: Long? = null,
            discountAmount: Long = 0,
        ): Checkout {
            return Checkout(
                id = 55,
                userId = 7,
                status = status,
                items = listOf(
                    CheckoutItem(skuId = 1, productName = "펜", optionSummary = "", unitPrice = 10_000, quantity = 2),
                ),
                userCouponId = userCouponId,
                discountAmount = discountAmount,
                expiresAt = now.plusSeconds(600),
                orderId = null,
            )
        }

        fun skuOf(price: Long = 10_000, availableQuantity: Int = 5, status: SkuStatus = SkuStatus.ON_SALE): Sku {
            return Sku(
                id = 1,
                productId = 101,
                firstOptionValue = "",
                secondOptionValue = "",
                price = price,
                availableQuantity = availableQuantity.toLong(),
                status = status,
                productStatus = ProductStatus.ON_SALE,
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

        beforeEach {
            clearAllMocks()
            every { skuRepository.findAll(listOf(1L)) } returns listOf(skuOf())
        }

        describe("현재 상태 비교") {
            it("가격이 같고 팔 수 있으면 아무 표시도 달지 않는다") {
                val result = checkoutViewHandler.view(checkoutOf(), DiscountCalculation.Calculated(emptyList()))

                result.priceChanged shouldBe false
                result.purchasable shouldBe true
                result.items.single().currentUnitPrice shouldBe 10_000
            }

            it("가격이 바뀌면 품목과 주문서에 priceChanged를 달고 얼린 단가는 그대로 둔다") {
                every { skuRepository.findAll(listOf(1L)) } returns listOf(skuOf(price = 12_000))

                val result = checkoutViewHandler.view(checkoutOf(), DiscountCalculation.Calculated(emptyList()))

                result.priceChanged shouldBe true
                result.items.single().priceChanged shouldBe true
                result.items.single().unitPrice shouldBe 10_000
                result.items.single().currentUnitPrice shouldBe 12_000
                result.totalAmount shouldBe 20_000
            }

            it("재고가 모자라거나 판매가 멈췄거나 SKU가 없으면 purchasable이 false다") {
                every { skuRepository.findAll(listOf(1L)) } returns listOf(skuOf(availableQuantity = 1))
                checkoutViewHandler.view(checkoutOf(), DiscountCalculation.Calculated(emptyList())).purchasable shouldBe
                    false

                every { skuRepository.findAll(listOf(1L)) } returns listOf(skuOf(status = SkuStatus.SUSPENDED))
                checkoutViewHandler.view(checkoutOf(), DiscountCalculation.Calculated(emptyList())).purchasable shouldBe
                    false

                every { skuRepository.findAll(listOf(1L)) } returns emptyList()
                val gone = checkoutViewHandler.view(checkoutOf(), DiscountCalculation.Calculated(emptyList()))
                gone.purchasable shouldBe false
                gone.items.single().currentUnitPrice shouldBe null
            }
        }

        describe("쿠폰") {
            it("쿠폰마다 결제 금액을 달고 주문서 금액 전체를 깎는 쿠폰은 목록에서 뺀다") {
                val calculation = DiscountCalculation.Calculated(listOf(couponOf(9, 3_000), couponOf(10, 20_000)))

                val result = checkoutViewHandler.view(checkoutOf(), calculation)

                result.couponsAvailable shouldBe true
                result.coupons.map { coupon -> coupon.userCouponId to coupon.payAmount } shouldBe listOf(9L to 17_000L)
            }

            it("쿠폰 서비스를 못 쓰면 couponsAvailable이 false이고 저장된 선택과 금액은 그대로 보인다") {
                val result = checkoutViewHandler.view(
                    checkoutOf(userCouponId = 9, discountAmount = 3_000),
                    DiscountCalculation.Unavailable,
                )

                result.couponsAvailable shouldBe false
                result.coupons shouldBe emptyList()
                result.selectedUserCouponId shouldBe 9
                result.payAmount shouldBe 17_000
            }

            it("열려 있지 않은 주문서는 쿠폰 서비스를 부르지 않는다") {
                checkoutViewHandler.calculate(checkoutOf(CheckoutStatus.ORDERED)) shouldBe
                    DiscountCalculation.Calculated(emptyList())

                verify(exactly = 0) { couponGateway.calculate(any(), any()) }
            }

            it("열려 있으면 총액으로 쿠폰 서비스에 계산을 맡긴다") {
                every { couponGateway.calculate(userId = 7, orderAmount = 20_000) } returns
                    DiscountCalculation.Unavailable

                checkoutViewHandler.calculate(checkoutOf()) shouldBe DiscountCalculation.Unavailable
            }
        }
    })
