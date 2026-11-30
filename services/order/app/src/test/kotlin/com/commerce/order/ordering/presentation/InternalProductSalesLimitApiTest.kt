package com.commerce.order.ordering.presentation

import com.commerce.order.OrderIntegrationTest
import com.commerce.order.config.InternalServiceAuthorizationManager.Companion.INTERNAL_SERVICE_TOKEN_HEADER
import com.commerce.support.Containers
import com.commerce.support.HttpResult
import com.commerce.support.InternalService
import com.commerce.support.TestClock
import com.commerce.support.eventually
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.sql.DriverManager
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class InternalProductSalesLimitApiTest : OrderIntegrationTest() {
    @Test
    fun `같은 종류의 집계가 상한만큼 돌고 있으면 새 요청은 바로 503이고 오래 걸린 요청은 기한에 503으로 끝난다`() {
        val from = TestClock.instant()
        val path = "/internal/v1/product-sales/top?from=$from&to=${from.plusSeconds(1)}&limit=10"
        val internalApi = orderApi.withHeader(INTERNAL_SERVICE_TOKEN_HEADER, InternalService.TOKEN)
        val pool = Executors.newSingleThreadExecutor()

        lockUnitsTable {
            val slow = pool.submit<HttpResult> { internalApi.get(path) }
            eventually { blockedStatements() shouldBe 1 }

            val rejected = internalApi.get(path)
            val timedOut = slow.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)

            rejected.status shouldBe 503
            rejected.map["code"] shouldBe "PRODUCT_SALES_BUSY"
            timedOut.status shouldBe 503
            timedOut.map["code"] shouldBe "PRODUCT_SALES_TIMEOUT"
        }
        pool.shutdownNow()

        internalApi.get(path).status shouldBe 200
    }

    private fun lockUnitsTable(block: () -> Unit) {
        DriverManager
            .getConnection(
                Containers.mysql.jdbcUrl,
                Containers.mysql.username,
                Containers.mysql.password,
            ).use { connection ->
                connection.createStatement().use { statement -> statement.execute("LOCK TABLES order_units WRITE") }
                try {
                    block()
                } finally {
                    connection.createStatement().use { statement -> statement.execute("UNLOCK TABLES") }
                }
            }
    }

    private fun blockedStatements(): Int {
        return orderDatabase
            .sql("SELECT COUNT(*) FROM information_schema.processlist WHERE state = 'Waiting for table metadata lock'")
            .query(Int::class.java)
            .single()
    }

    companion object {
        private const val TIMEOUT_SECONDS = 30L
    }
}
