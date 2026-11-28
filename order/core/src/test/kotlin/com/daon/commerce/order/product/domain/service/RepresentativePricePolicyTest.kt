package com.daon.commerce.order.product.domain.service

import com.daon.commerce.order.product.domain.ProductStatus
import com.daon.commerce.order.product.domain.Sku
import com.daon.commerce.order.product.domain.SkuStatus
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe

class RepresentativePricePolicyTest :
    DescribeSpec({
        fun sku(price: Long, status: SkuStatus = SkuStatus.ON_SALE, stock: Int = 5): Sku {
            return Sku(
                id = price,
                productId = 42,
                firstOptionValue = "옵션$price",
                secondOptionValue = "",
                price = price,
                stock = stock,
                status = status,
                productStatus = ProductStatus.ON_SALE,
            )
        }

        describe("대표가") {
            it("판매중 SKU의 최저가다") {
                RepresentativePricePolicy.of(listOf(sku(30_000), sku(10_000), sku(20_000))) shouldBe 10_000
            }

            it("품절인 SKU도 대표가가 된다") {
                RepresentativePricePolicy.of(listOf(sku(10_000, stock = 0), sku(20_000))) shouldBe 10_000
            }

            it("판매중 SKU가 없으면 중지 SKU의 최저가다") {
                RepresentativePricePolicy.of(
                    listOf(sku(30_000, SkuStatus.SUSPENDED), sku(20_000, SkuStatus.SUSPENDED)),
                ) shouldBe 20_000
            }

            it("삭제된 SKU는 가격이 낮아도 보지 않는다") {
                RepresentativePricePolicy.of(listOf(sku(1_000, SkuStatus.DELETED), sku(20_000))) shouldBe 20_000
                RepresentativePricePolicy.of(
                    listOf(sku(1_000, SkuStatus.DELETED), sku(20_000, SkuStatus.SUSPENDED)),
                ) shouldBe 20_000
            }

            it("살아 있는 SKU가 없으면 계산할 수 없다") {
                shouldThrow<IllegalStateException> {
                    RepresentativePricePolicy.of(listOf(sku(1_000, SkuStatus.DELETED)))
                }
            }
        }
    })
