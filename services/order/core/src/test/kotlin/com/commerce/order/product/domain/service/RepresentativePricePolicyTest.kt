package com.commerce.order.product.domain.service

import com.commerce.order.product.domain.SkuStatus
import com.commerce.order.product.domain.sku
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe

class RepresentativePricePolicyTest :
    DescribeSpec({
        describe("대표가") {
            it("판매중 SKU의 최저가다") {
                RepresentativePricePolicy.of(
                    listOf(
                        sku(id = 30_000, price = 30_000),
                        sku(id = 10_000, price = 10_000),
                        sku(id = 20_000, price = 20_000),
                    ),
                ) shouldBe 10_000
            }

            it("품절인 SKU도 대표가가 된다") {
                RepresentativePricePolicy.of(
                    listOf(sku(id = 10_000, price = 10_000, availableQuantity = 0), sku(id = 20_000, price = 20_000)),
                ) shouldBe 10_000
            }

            it("판매중 SKU가 없으면 중지 SKU의 최저가다") {
                RepresentativePricePolicy.of(
                    listOf(
                        sku(id = 30_000, price = 30_000, status = SkuStatus.SUSPENDED),
                        sku(id = 20_000, price = 20_000, status = SkuStatus.SUSPENDED),
                    ),
                ) shouldBe 20_000
            }

            it("삭제된 SKU는 가격이 낮아도 보지 않는다") {
                val deleted = sku(id = 1_000, price = 1_000, status = SkuStatus.DELETED)

                RepresentativePricePolicy.of(listOf(deleted, sku(id = 20_000, price = 20_000))) shouldBe 20_000
                RepresentativePricePolicy.of(
                    listOf(deleted, sku(id = 20_000, price = 20_000, status = SkuStatus.SUSPENDED)),
                ) shouldBe 20_000
            }

            it("살아 있는 SKU가 없으면 계산할 수 없다") {
                shouldThrow<IllegalStateException> {
                    RepresentativePricePolicy.of(listOf(sku(id = 1_000, price = 1_000, status = SkuStatus.DELETED)))
                }
            }
        }
    })
