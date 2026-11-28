package com.daon.commerce.order.config

import com.zaxxer.hikari.HikariDataSource
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import java.time.Duration

class OrderConfigTest :
    DescribeSpec({
        fun poolOf(size: Int): HikariDataSource {
            val dataSource = HikariDataSource()
            dataSource.maximumPoolSize = size
            return dataSource
        }

        describe("상품 읽기 정책 빈") {
            it("읽기·판매 집계 동시 실행 합이 order 커넥션 풀보다 작으면 설정을 그대로 정책으로 만든다") {
                val policy = OrderConfig().productReadPolicy(
                    ProductReadProperties(),
                    ProductSalesProperties(),
                    poolOf(20),
                )

                policy.lookupConcurrency shouldBe 6
                policy.scanConcurrency shouldBe 1
                policy.searchConcurrency shouldBe 3
                policy.displayConcurrency shouldBe 2
                policy.queryTimeout shouldBe Duration.ofSeconds(3)
                policy.lookupQueryTimeout shouldBe Duration.ofSeconds(1)
            }

            it("합이 커넥션 풀 크기 이상이면 기동에 실패한다") {
                shouldThrow<IllegalArgumentException> {
                    OrderConfig().productReadPolicy(ProductReadProperties(), ProductSalesProperties(), poolOf(15))
                }
                shouldThrow<IllegalArgumentException> {
                    OrderConfig().productReadPolicy(
                        ProductReadProperties(lookupConcurrency = 32, searchConcurrency = 8),
                        ProductSalesProperties(),
                        poolOf(20),
                    )
                }
            }
        }
    })
