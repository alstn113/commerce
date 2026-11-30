package com.daon.commerce.order.ordering.domain.service

import com.daon.commerce.order.ordering.domain.service.StockAvailabilityPolicy.Availability
import com.daon.commerce.order.product.domain.ProductStatus
import com.daon.commerce.order.product.domain.Sku
import com.daon.commerce.order.product.domain.SkuStatus
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe

class StockAvailabilityPolicyTest :
    DescribeSpec({
        fun sku(
            id: Long,
            stock: Int,
            status: SkuStatus = SkuStatus.ON_SALE,
            productStatus: ProductStatus = ProductStatus.ON_SALE,
        ): Sku {
            return Sku(
                id = id,
                productId = 7,
                firstOptionValue = "",
                secondOptionValue = "",
                price = 1_000,
                stock = stock,
                status = status,
                productStatus = productStatus,
            )
        }

        describe("주문 전 재고 거르기") {
            it("재고가 요청 수량과 같으면 주문할 수 있다") {
                StockAvailabilityPolicy.check(
                    requested = mapOf(1L to 3),
                    skus = mapOf(1L to sku(id = 1, stock = 3)),
                    returning = emptyMap(),
                ) shouldBe Availability.AVAILABLE
            }
            it("재고가 하나라도 모자라면 재고 부족이다") {
                StockAvailabilityPolicy.check(
                    requested = mapOf(1L to 1, 2L to 2),
                    skus = mapOf(1L to sku(id = 1, stock = 5), 2L to sku(id = 2, stock = 1)),
                    returning = emptyMap(),
                ) shouldBe Availability.OUT_OF_STOCK
            }
            it("이전 대기 주문이 돌려줄 수량을 재고에 더해 판단한다") {
                StockAvailabilityPolicy.check(
                    requested = mapOf(1L to 2),
                    skus = mapOf(1L to sku(id = 1, stock = 0)),
                    returning = mapOf(1L to 2),
                ) shouldBe Availability.AVAILABLE
            }
            it("읽지 못한 SKU와 중지·삭제된 SKU·상품은 판매 불가다") {
                StockAvailabilityPolicy.check(
                    requested = mapOf(9L to 1),
                    skus = emptyMap(),
                    returning = emptyMap(),
                ) shouldBe Availability.UNAVAILABLE
                listOf(
                    sku(id = 1, stock = 9, status = SkuStatus.SUSPENDED),
                    sku(id = 1, stock = 9, status = SkuStatus.DELETED),
                    sku(id = 1, stock = 9, productStatus = ProductStatus.SUSPENDED),
                    sku(id = 1, stock = 9, productStatus = ProductStatus.DELETED),
                ).forEach { unavailable ->
                    StockAvailabilityPolicy.check(
                        requested = mapOf(1L to 1),
                        skus = mapOf(1L to unavailable),
                        returning = emptyMap(),
                    ) shouldBe Availability.UNAVAILABLE
                }
            }
            it("판매 불가와 재고 부족이 함께 있으면 판매 불가가 먼저다") {
                StockAvailabilityPolicy.check(
                    requested = mapOf(1L to 5, 2L to 1),
                    skus = mapOf(
                        1L to sku(id = 1, stock = 0),
                        2L to sku(id = 2, stock = 9, status = SkuStatus.SUSPENDED),
                    ),
                    returning = emptyMap(),
                ) shouldBe Availability.UNAVAILABLE
            }
        }
    })
