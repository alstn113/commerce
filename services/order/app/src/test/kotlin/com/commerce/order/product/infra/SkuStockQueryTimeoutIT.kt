package com.commerce.order.product.infra

import com.commerce.order.OrderIntegrationTest
import com.commerce.order.product.application.SkuRepository
import com.commerce.support.Containers
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.dao.QueryTimeoutException
import java.sql.DriverManager
import java.time.Duration

class SkuStockQueryTimeoutIT : OrderIntegrationTest() {
    @Autowired lateinit var skuRepository: SkuRepository

    @Test
    fun `재고 합 쿼리는 호출자가 넘긴 기한까지 기다리고 조회 기한 1초로 고정되지 않는다`() {
        val productId = product(10_000)

        val elapsed = lockSkusTable {
            val startedAt = System.nanoTime()
            shouldThrow<QueryTimeoutException> {
                skuRepository.availableStockOf(
                    productIds = listOf(productId),
                    queryTimeout = Duration.ofSeconds(2),
                )
            }
            Duration.ofNanos(System.nanoTime() - startedAt)
        }

        (elapsed >= Duration.ofMillis(1_500)) shouldBe true
        skuRepository.availableStockOf(
            productIds = listOf(productId),
            queryTimeout = Duration.ofSeconds(2),
        ) shouldBe mapOf(productId to 100)
    }

    private fun <T> lockSkusTable(block: () -> T): T {
        DriverManager
            .getConnection(
                Containers.mysql.jdbcUrl,
                Containers.mysql.username,
                Containers.mysql.password,
            ).use { connection ->
                connection.createStatement().use { statement -> statement.execute("LOCK TABLES skus WRITE") }
                try {
                    return block()
                } finally {
                    connection.createStatement().use { statement -> statement.execute("UNLOCK TABLES") }
                }
            }
    }
}
