package com.daon.commerce.order.product.presentation

import com.daon.commerce.order.config.InternalServiceAuthorizationManager.Companion.INTERNAL_SERVICE_TOKEN_HEADER
import com.daon.commerce.system.support.AbstractApiTest
import com.daon.commerce.system.support.Env
import com.daon.commerce.system.support.HttpResult
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.sql.DriverManager
import java.time.Duration
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class InternalProductLimitApiTest : AbstractApiTest() {
    @Test
    fun `같은 종류의 읽기가 상한만큼 돌고 있으면 새 요청은 바로 503이고 오래 걸린 요청은 기한에 503으로 끝난다`() {
        product(10_000)
        val path = "/internal/products/scan?size=10"
        val internalApi = orderApi.withHeader(INTERNAL_SERVICE_TOKEN_HEADER, Env.internalServiceToken)
        val pool = Executors.newSingleThreadExecutor()

        lockProductsTable {
            val slow = pool.submit<HttpResult> { internalApi.get(path) }
            eventually { blockedStatements() shouldBe 1 }

            val rejected = internalApi.get(path)
            val timedOut = slow.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)

            rejected.status shouldBe 503
            rejected.map["code"] shouldBe "PRODUCT_READ_BUSY"
            timedOut.status shouldBe 503
            timedOut.map["code"] shouldBe "PRODUCT_READ_TIMEOUT"
        }
        pool.shutdownNow()

        internalApi.get(path).status shouldBe 200
    }

    @Test
    fun `상품 조회와 공개 목록은 일반 쿼리 기한보다 짧은 조회 기한에 503으로 끝난다`() {
        val productId = product(10_000)
        val internalApi = orderApi.withHeader(INTERNAL_SERVICE_TOKEN_HEADER, Env.internalServiceToken)

        lockProductsTable {
            val lookupStartedAt = System.nanoTime()
            val lookup = internalApi.get("/internal/products?ids=$productId")
            val lookupElapsed = Duration.ofNanos(System.nanoTime() - lookupStartedAt)
            val listingStartedAt = System.nanoTime()
            val listing = orderApi.get("/products")
            val listingElapsed = Duration.ofNanos(System.nanoTime() - listingStartedAt)

            listOf(lookup, listing).forEach { response ->
                response.status shouldBe 503
                response.map["code"] shouldBe "PRODUCT_READ_TIMEOUT"
            }
            (lookupElapsed < SHORTER_THAN_QUERY_TIMEOUT) shouldBe true
            (listingElapsed < SHORTER_THAN_QUERY_TIMEOUT) shouldBe true
        }

        internalApi.get("/internal/products?ids=$productId").status shouldBe 200
    }

    private fun lockProductsTable(block: () -> Unit) {
        DriverManager.getConnection(Env.url("order_db"), "root", "root").use { connection ->
            connection.createStatement().use { statement -> statement.execute("LOCK TABLES products WRITE") }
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
        private val SHORTER_THAN_QUERY_TIMEOUT = Duration.ofMillis(1_800)
    }
}
