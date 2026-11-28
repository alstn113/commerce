package com.daon.commerce.e2e

import com.daon.commerce.system.support.Http
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.net.URLEncoder
import java.sql.DriverManager

class CatalogSearchEndToEndTest {
    private val environment = E2eEnv
    private val gateway = Http { environment.gatewayUrl }

    @Test
    fun `관리자가 만든 상품이 gateway를 통해 검색되고 가격 변경과 삭제가 반영된다`() {
        check(environment.catalogUrl.isNotBlank())
        val operator = gateway.withToken(operatorToken())
        val keyword = "3searchable${System.nanoTime()}"
        val created = operator.post(
            path = "/products",
            body = mapOf("name" to keyword, "price" to 20_000, "stock" to INITIAL_STOCK),
        )
        val productId = (created.map["productId"] as Number).toLong()
        val skuId = ((created.map["skuIds"] as List<*>).single() as Number).toLong()

        eventually(timeoutMs = SEARCH_TIMEOUT_MILLIS) { search(keyword) shouldBe listOf(productId) }
        eventually(timeoutMs = SEARCH_TIMEOUT_MILLIS) { search(keyword, "minPrice=24000") shouldBe emptyList() }

        operator.patch("/products/$productId/skus/$skuId", mapOf("price" to 25_000)).status shouldBe 200

        eventually(timeoutMs = SEARCH_TIMEOUT_MILLIS) { search(keyword, "minPrice=24000") shouldBe listOf(productId) }
        gateway.get("/catalog/search?q=$keyword").map["items"].let { items ->
            ((items as List<*>).single() as Map<*, *>)["price"] shouldBe 25_000
        }

        operator.delete("/products/$productId").status shouldBe 204

        eventually(timeoutMs = SEARCH_TIMEOUT_MILLIS) { search(keyword) shouldBe emptyList() }
    }

    private fun search(keyword: String, extra: String = ""): List<Long> {
        val response = gateway.get("/catalog/search?q=${URLEncoder.encode(keyword, Charsets.UTF_8)}&$extra")
        response.status shouldBe 200
        return (response.map["items"] as List<*>).map { item -> ((item as Map<*, *>)["productId"] as Number).toLong() }
    }

    private fun operatorToken(): String {
        val email = "searcher-${System.nanoTime()}@example.com"
        val registered = gateway.post(
            path = "/users",
            body = mapOf("email" to email, "password" to PASSWORD, "name" to "운영자"),
        )
        registered.status shouldBe 201
        val userId = (registered.map["userId"] as Number).toLong()
        DriverManager.getConnection(environment.url("user_db"), "root", "root").use { connection ->
            connection.prepareStatement("UPDATE users SET role = 'ADMIN' WHERE id = ?").use { statement ->
                statement.setLong(1, userId)
                statement.executeUpdate()
            }
        }
        val login = gateway.post(path = "/auth/tokens", body = mapOf("email" to email, "password" to PASSWORD))
        login.status shouldBe 200
        return login.map["accessToken"] as String
    }

    companion object {
        private const val INITIAL_STOCK = 3
        private const val PASSWORD = "password-1234"
        private const val SEARCH_TIMEOUT_MILLIS = 60_000L
    }
}
