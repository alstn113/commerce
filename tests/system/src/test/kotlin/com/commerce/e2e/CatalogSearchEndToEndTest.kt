package com.commerce.e2e

import com.commerce.support.Http
import com.commerce.support.eventually
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.net.URLEncoder
import java.sql.DriverManager

class CatalogSearchEndToEndTest {
    private val environment = E2eEnv
    private val gateway = Http { environment.gatewayUrl }

    @Test
    fun `관리자가 만든 상품이 gateway를 통해 검색되고 가격 변경과 삭제가 반영된다`() {
        val operator = gateway.withToken(tokenOf(admin = true))
        val keyword = "3searchable${System.nanoTime()}"
        val created = operator.post(
            path = "/api/v1/products",
            body = mapOf("name" to keyword, "price" to 20_000, "stock" to INITIAL_STOCK),
        )
        val productId = (created.map["productId"] as Number).toLong()
        val skuId = ((created.map["skuIds"] as List<*>).single() as Number).toLong()

        eventually(timeoutMillis = SEARCH_TIMEOUT_MILLIS) { search(keyword) shouldBe listOf(productId) }
        eventually(timeoutMillis = SEARCH_TIMEOUT_MILLIS) { search(keyword, "minPrice=24000") shouldBe emptyList() }

        operator.patch("/api/v1/products/$productId/skus/$skuId", mapOf("price" to 25_000)).status shouldBe 200

        eventually(
            timeoutMillis = SEARCH_TIMEOUT_MILLIS,
        ) { search(keyword, "minPrice=24000") shouldBe listOf(productId) }
        gateway.get("/api/v1/catalog/search?q=$keyword").map["items"].let { items ->
            ((items as List<*>).single() as Map<*, *>)["price"] shouldBe 25_000
        }

        operator.delete("/api/v1/products/$productId").status shouldBe 204

        eventually(timeoutMillis = SEARCH_TIMEOUT_MILLIS) { search(keyword) shouldBe emptyList() }
    }

    @Test
    fun `옵션 상품은 대표가로 검색되고 SKU 하나가 품절돼도 보이다가 모든 SKU가 품절되면 검색에서 빠진다`() {
        val operator = gateway.withToken(tokenOf(admin = true))
        val keyword = "1optioned${System.nanoTime()}"
        val created = operator.post(
            path = "/api/v1/products",
            body = mapOf(
                "name" to keyword,
                "optionNames" to listOf("색상"),
                "skus" to listOf(
                    mapOf("firstOptionValue" to "빨강", "price" to 10_000, "stock" to 1),
                    mapOf("firstOptionValue" to "파랑", "price" to 20_000, "stock" to 1),
                ),
            ),
        )
        created.status shouldBe 200
        val productId = (created.map["productId"] as Number).toLong()
        val (red, blue) = (created.map["skuIds"] as List<*>).map { skuId -> (skuId as Number).toLong() }

        eventually(timeoutMillis = SEARCH_TIMEOUT_MILLIS) { search(keyword) shouldBe listOf(productId) }
        gateway.get("/api/v1/catalog/search?q=$keyword").map["items"].let { items ->
            ((items as List<*>).single() as Map<*, *>)["price"] shouldBe 10_000
        }
        search(keyword, "maxPrice=15000") shouldBe listOf(productId)
        search(keyword, "minPrice=15000") shouldBe emptyList()

        buy(skuId = red)
        search(keyword) shouldBe listOf(productId)
        buy(skuId = blue)

        eventually(timeoutMillis = SEARCH_TIMEOUT_MILLIS) { search(keyword) shouldBe emptyList() }
    }

    private fun buy(skuId: Long) {
        val buyer = gateway.withToken(tokenOf(admin = false))
        buyer.post("/api/v1/cart/items/$skuId", mapOf("quantity" to 1)).status shouldBe 200
        val checkout = buyer.post("/api/v1/checkouts", mapOf("skuIds" to listOf(skuId)))
        checkout.status shouldBe 201
        buyer
            .post(
                path = "/api/v1/checkouts/${(checkout.map["checkoutId"] as Number).toLong()}/orders",
                body = mapOf("expectedAmount" to (checkout.map["payAmount"] as Number).toLong()),
            ).status shouldBe 200
    }

    private fun search(keyword: String, extra: String = ""): List<Long> {
        val response = gateway.get("/api/v1/catalog/search?q=${URLEncoder.encode(keyword, Charsets.UTF_8)}&$extra")
        response.status shouldBe 200
        return (response.map["items"] as List<*>).map { item -> ((item as Map<*, *>)["productId"] as Number).toLong() }
    }

    private fun tokenOf(admin: Boolean): String {
        val email = "searcher-${System.nanoTime()}@example.com"
        val registered = gateway.post(
            path = "/api/v1/users",
            body = mapOf("email" to email, "password" to PASSWORD, "name" to "운영자"),
        )
        registered.status shouldBe 201
        val userId = (registered.map["userId"] as Number).toLong()
        if (admin) {
            DriverManager.getConnection(environment.url("user_db"), "root", "root").use { connection ->
                connection.prepareStatement("UPDATE users SET role = 'ADMIN' WHERE id = ?").use { statement ->
                    statement.setLong(1, userId)
                    statement.executeUpdate()
                }
            }
        }
        val login = gateway.post(path = "/api/v1/auth/tokens", body = mapOf("email" to email, "password" to PASSWORD))
        login.status shouldBe 200
        return login.map["accessToken"] as String
    }

    companion object {
        private const val INITIAL_STOCK = 3
        private const val PASSWORD = "password-1234"
        private const val SEARCH_TIMEOUT_MILLIS = 60_000L
    }
}
