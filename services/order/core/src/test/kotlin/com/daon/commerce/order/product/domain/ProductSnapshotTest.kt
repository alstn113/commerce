package com.daon.commerce.order.product.domain

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe

class ProductSnapshotTest :
    DescribeSpec({
        fun sku(
            id: Long,
            price: Long,
            stock: Int,
            status: SkuStatus = SkuStatus.ON_SALE,
        ): Sku {
            return Sku(
                id = id,
                productId = 42,
                firstOptionValue = "옵션$id",
                secondOptionValue = "",
                price = price,
                stock = stock,
                status = status,
                productStatus = ProductStatus.ON_SALE,
            )
        }

        fun snapshot(): ProductSnapshot {
            return ProductSnapshot(
                product = Product(
                    id = 42,
                    name = "애플워치",
                    category = "cat-017",
                    price = 10_000,
                    optionNames = listOf("색상"),
                    status = ProductStatus.ON_SALE,
                    version = 3,
                ),
                skus = listOf(
                    sku(id = 1, price = 10_000, stock = 3),
                    sku(id = 2, price = 20_000, stock = 4, status = SkuStatus.SUSPENDED),
                    sku(id = 3, price = 5_000, stock = 9, status = SkuStatus.DELETED),
                ),
            )
        }

        describe("판매 가능 재고와 살아 있는 SKU") {
            it("재고 합은 판매중 SKU만 더한다") {
                snapshot().availableStock shouldBe 3
            }

            it("삭제된 SKU는 살아 있는 SKU에서 빠진다") {
                snapshot().aliveSkus.map { sku -> sku.id } shouldBe listOf(1L, 2L)
            }
        }

        describe("상품 변경") {
            it("상품 상태를 바꾸면 삭제 SKU를 포함한 모든 SKU의 복제 상태가 같이 바뀌고 SKU 자체 상태는 그대로다") {
                val suspended = snapshot().withProductChange(ProductChange(status = ProductStatus.SUSPENDED))

                suspended.product.status shouldBe ProductStatus.SUSPENDED
                suspended.skus.map { sku -> sku.productStatus }.distinct() shouldBe listOf(ProductStatus.SUSPENDED)
                suspended.skus.map { sku -> sku.status } shouldBe snapshot().skus.map { sku -> sku.status }
            }

            it("바뀐 것이 없으면 같은 스냅샷이다") {
                snapshot().withProductChange(ProductChange(name = "애플워치")) shouldBe snapshot()
            }
        }

        describe("SKU 변경") {
            it("가격을 바꾸면 대표가를 다시 계산한다") {
                val changed = snapshot().withSkuChange(skuId = 1, change = SkuChange(price = 30_000))

                changed.product.price shouldBe 30_000
                changed.sku(1)?.price shouldBe 30_000
            }

            it("대표가에 영향이 없는 SKU만 바꿔도 스냅샷은 달라진다") {
                val changed = snapshot().withSkuChange(skuId = 2, change = SkuChange(price = 25_000))

                changed.product.price shouldBe 10_000
                (changed == snapshot()) shouldBe false
            }
        }
    })
