package com.commerce.e2e.steps

import com.commerce.e2e.E2eEnv
import io.kotest.matchers.shouldBe
import java.sql.DriverManager

class ProductSteps {
    fun create(admin: Account, price: Long, stock: Int = DEFAULT_STOCK): Product {
        val response = admin.api.post(
            path = "/api/v1/products",
            body = mapOf("name" to "상품$price", "price" to price, "stock" to stock),
        )
        response.status shouldBe 200
        return Product(
            productId = (response.map["productId"] as Number).toLong(),
            skuId = ((response.map["skuIds"] as List<*>).single() as Number).toLong(),
        )
    }

    fun stock(product: Product): Int {
        return DriverManager.getConnection(E2eEnv.url("order_db"), "root", "root").use { connection ->
            connection.prepareStatement(
                "SELECT COALESCE(SUM(stock), 0) FROM skus WHERE product_id = ?",
            ).use { statement ->
                statement.setLong(1, product.productId)
                statement.executeQuery().use { resultSet ->
                    resultSet.next()
                    resultSet.getInt(1)
                }
            }
        }
    }

    companion object {
        private const val DEFAULT_STOCK = 100
    }
}
