package com.daon.commerce.order.product.domain

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe

class SkuTest :
    DescribeSpec({
        fun sku(status: SkuStatus = SkuStatus.ON_SALE, productStatus: ProductStatus = ProductStatus.ON_SALE): Sku {
            return Sku(
                id = 9001,
                productId = 42,
                firstOptionValue = "빨강",
                secondOptionValue = "M",
                price = 299_000,
                stock = 10,
                status = status,
                productStatus = productStatus,
            )
        }

        describe("구매 가능") {
            it("SKU와 상품이 모두 판매중일 때만 구매할 수 있다") {
                sku().isPurchasable shouldBe true
                sku(status = SkuStatus.SUSPENDED).isPurchasable shouldBe false
                sku(status = SkuStatus.DELETED).isPurchasable shouldBe false
                sku(productStatus = ProductStatus.SUSPENDED).isPurchasable shouldBe false
                sku(productStatus = ProductStatus.DELETED).isPurchasable shouldBe false
            }

            it("삭제된 SKU만 살아 있지 않다") {
                SkuStatus.entries.filter { status -> sku(status = status).isAlive } shouldBe
                    listOf(SkuStatus.ON_SALE, SkuStatus.SUSPENDED)
            }
        }

        describe("옵션 요약") {
            it("축 이름과 값을 짝지어 적는다") {
                sku().optionSummary(listOf("색상", "사이즈")) shouldBe "색상: 빨강 / 사이즈: M"
                sku().optionSummary(listOf("색상")) shouldBe "색상: 빨강"
                sku().optionSummary(emptyList()) shouldBe ""
            }
        }

        describe("변경") {
            it("가격과 상태만 바꾸고 재고는 건드리지 않는다") {
                val changed = sku().change(SkuChange(price = 250_000, status = SkuStatus.SUSPENDED))

                changed shouldBe sku(status = SkuStatus.SUSPENDED).copy(price = 250_000)
                changed.stock shouldBe 10
            }

            it("가격은 1원부터 상품 최대가까지다") {
                sku().change(SkuChange(price = 1)).price shouldBe 1
                sku().change(SkuChange(price = Product.MAX_PRICE)).price shouldBe Product.MAX_PRICE
                shouldThrow<IllegalArgumentException> { sku().change(SkuChange(price = 0)) }
                shouldThrow<IllegalArgumentException> { sku().change(SkuChange(price = Product.MAX_PRICE + 1)) }
            }
        }
    })
