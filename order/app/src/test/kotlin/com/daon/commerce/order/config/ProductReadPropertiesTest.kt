package com.daon.commerce.order.config

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import java.time.Duration

class ProductReadPropertiesTest :
    DescribeSpec({
        describe("상품 읽기 설정") {
            it("값을 주지 않으면 합이 열 개인 기본 한도와 1초 조회 기한으로 만든다") {
                val properties = ProductReadProperties()

                properties.lookupConcurrency shouldBe 6
                properties.scanConcurrency shouldBe 1
                properties.searchConcurrency shouldBe 3
                properties.queryTimeout shouldBe Duration.ofSeconds(3)
                properties.lookupQueryTimeout shouldBe Duration.ofSeconds(1)
            }

            it("동시 실행 수나 기한이 0 이하이면 모든 요청이 거절되므로 만들지 못한다") {
                shouldThrow<IllegalArgumentException> { ProductReadProperties(lookupConcurrency = 0) }
                shouldThrow<IllegalArgumentException> { ProductReadProperties(scanConcurrency = 0) }
                shouldThrow<IllegalArgumentException> { ProductReadProperties(searchConcurrency = 0) }
                shouldThrow<IllegalArgumentException> { ProductReadProperties(queryTimeout = Duration.ZERO) }
                shouldThrow<IllegalArgumentException> { ProductReadProperties(lookupQueryTimeout = Duration.ZERO) }
            }

            it("동시 실행 합이 커넥션 풀보다 작으면 통과하고 같거나 크면 주문·결제 몫이 없어 거절한다") {
                ProductReadProperties().requireWithin(connectionPoolSize = 20)
                ProductReadProperties().requireWithin(connectionPoolSize = 11)

                shouldThrow<IllegalArgumentException> { ProductReadProperties().requireWithin(10) }
                shouldThrow<IllegalArgumentException> {
                    ProductReadProperties(lookupConcurrency = 32, searchConcurrency = 8).requireWithin(20)
                }
            }
        }
    })
