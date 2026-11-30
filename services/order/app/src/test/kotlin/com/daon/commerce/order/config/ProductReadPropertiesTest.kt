package com.daon.commerce.order.config

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import java.time.Duration

class ProductReadPropertiesTest :
    DescribeSpec({
        describe("상품 읽기 설정") {
            it("값을 주지 않으면 합이 열두 개(전시 몫 2 포함)인 기본 한도와 1초 조회 기한으로 만든다") {
                val properties = ProductReadProperties()

                properties.lookupConcurrency shouldBe 6
                properties.scanConcurrency shouldBe 1
                properties.searchConcurrency shouldBe 3
                properties.displayConcurrency shouldBe 2
                properties.queryTimeout shouldBe Duration.ofSeconds(3)
                properties.lookupQueryTimeout shouldBe Duration.ofSeconds(1)
            }

            it("동시 실행 수나 기한이 0 이하이면 모든 요청이 거절되므로 만들지 못한다") {
                shouldThrow<IllegalArgumentException> { ProductReadProperties(lookupConcurrency = 0) }
                shouldThrow<IllegalArgumentException> { ProductReadProperties(scanConcurrency = 0) }
                shouldThrow<IllegalArgumentException> { ProductReadProperties(searchConcurrency = 0) }
                shouldThrow<IllegalArgumentException> { ProductReadProperties(displayConcurrency = 0) }
                shouldThrow<IllegalArgumentException> { ProductReadProperties(queryTimeout = Duration.ZERO) }
                shouldThrow<IllegalArgumentException> { ProductReadProperties(lookupQueryTimeout = Duration.ZERO) }
            }

            it("읽기 몫과 판매 집계 몫의 합이 커넥션 풀보다 작으면 통과하고 같거나 크면 주문·결제 몫이 없어 거절한다") {
                ProductReadProperties().requireWithin(connectionPoolSize = 20, salesConcurrency = 3)
                ProductReadProperties().requireWithin(connectionPoolSize = 16, salesConcurrency = 3)

                shouldThrow<IllegalArgumentException> {
                    ProductReadProperties().requireWithin(connectionPoolSize = 15, salesConcurrency = 3)
                }
                shouldThrow<IllegalArgumentException> {
                    ProductReadProperties(lookupConcurrency = 32, searchConcurrency = 8)
                        .requireWithin(connectionPoolSize = 20, salesConcurrency = 3)
                }
            }

            it("판매 집계 몫을 빼면 통과하던 풀 크기도 합산하면 거절한다") {
                ProductReadProperties().requireWithin(connectionPoolSize = 13, salesConcurrency = 0)

                shouldThrow<IllegalArgumentException> {
                    ProductReadProperties().requireWithin(connectionPoolSize = 13, salesConcurrency = 3)
                }
            }
        }
    })
