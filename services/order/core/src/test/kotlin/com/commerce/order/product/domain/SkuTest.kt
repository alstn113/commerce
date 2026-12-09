package com.commerce.order.product.domain

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe

class SkuTest :
    DescribeSpec({
        val redMedium = sku(
            id = 9001,
            firstOptionValue = "빨강",
            secondOptionValue = "M",
            availableQuantity = 10,
        )

        describe("구매 가능") {
            it("SKU와 상품이 모두 판매중일 때만 구매할 수 있다") {
                redMedium.isPurchasable shouldBe true
                redMedium.copy(status = SkuStatus.SUSPENDED).isPurchasable shouldBe false
                redMedium.copy(status = SkuStatus.DELETED).isPurchasable shouldBe false
                redMedium.copy(productStatus = ProductStatus.SUSPENDED).isPurchasable shouldBe false
                redMedium.copy(productStatus = ProductStatus.DELETED).isPurchasable shouldBe false
            }

            it("삭제된 SKU만 살아 있지 않다") {
                SkuStatus.entries.filter { status -> redMedium.copy(status = status).isAlive } shouldBe
                    listOf(SkuStatus.ON_SALE, SkuStatus.SUSPENDED)
            }
        }

        describe("옵션 요약") {
            it("축 이름과 값을 짝지어 적는다") {
                redMedium.optionSummary(listOf("색상", "사이즈")) shouldBe "색상: 빨강 / 사이즈: M"
                redMedium.optionSummary(listOf("색상")) shouldBe "색상: 빨강"
                redMedium.optionSummary(emptyList()) shouldBe ""
            }
        }

        describe("변경") {
            it("가격과 상태만 바꾸고 재고는 건드리지 않는다") {
                val changed = redMedium.change(SkuChange(price = 250_000, status = SkuStatus.SUSPENDED))

                changed shouldBe redMedium.copy(price = 250_000, status = SkuStatus.SUSPENDED)
                changed.availableQuantity shouldBe 10L
            }

            it("가격은 1원부터 상품 최대가까지다") {
                redMedium.change(SkuChange(price = 1)).price shouldBe 1
                redMedium.change(SkuChange(price = Product.MAX_PRICE)).price shouldBe Product.MAX_PRICE
                shouldThrow<IllegalArgumentException> { redMedium.change(SkuChange(price = 0)) }
                shouldThrow<IllegalArgumentException> { redMedium.change(SkuChange(price = Product.MAX_PRICE + 1)) }
            }
        }
    })
