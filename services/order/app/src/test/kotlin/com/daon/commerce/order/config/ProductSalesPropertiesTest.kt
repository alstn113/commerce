package com.daon.commerce.order.config

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import java.time.Duration

class ProductSalesPropertiesTest :
    DescribeSpec({
        describe("판매 집계 설정") {
            it("값을 주지 않으면 기본 한도로 만든다") {
                val properties = ProductSalesProperties()

                properties.maxWindow shouldBe Duration.ofHours(24)
                properties.defaultPageOrders shouldBe 2_000
                properties.maxPageOrders shouldBe 5_000
                properties.maxTopLimit shouldBe 500
                properties.pageConcurrency shouldBe 2
                properties.topConcurrency shouldBe 1
            }

            it("동시 실행 수나 기한이 0 이하이면 모든 요청이 거절되므로 만들지 못한다") {
                shouldThrow<IllegalArgumentException> { ProductSalesProperties(pageConcurrency = 0) }
                shouldThrow<IllegalArgumentException> { ProductSalesProperties(topConcurrency = 0) }
                shouldThrow<IllegalArgumentException> { ProductSalesProperties(queryTimeout = Duration.ZERO) }
                shouldThrow<IllegalArgumentException> { ProductSalesProperties(maxWindow = Duration.ZERO) }
            }

            it("기본 쪽 크기가 최대 쪽 크기보다 크면 만들지 못한다") {
                shouldThrow<IllegalArgumentException> {
                    ProductSalesProperties(defaultPageOrders = 6_000, maxPageOrders = 5_000)
                }
            }
        }
    })
