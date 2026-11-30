package com.commerce.e2e.steps

import io.kotest.matchers.shouldBe

class OrderSteps {
    fun place(account: Account, vararg products: Product): Long {
        val response = account.api.post(
            path = "/api/v1/orders",
            body = mapOf("skuIds" to products.map { product -> product.skuId }),
        )
        response.status shouldBe 200
        return (response.map["orderId"] as Number).toLong()
    }

    fun status(account: Account, orderId: Long): String {
        return account.api.get("/api/v1/orders/$orderId").map["status"] as String
    }

    fun couponResult(account: Account, orderId: Long): String? {
        return account.api.get("/api/v1/orders/$orderId").map["couponResult"] as String?
    }

    fun cancel(account: Account, orderId: Long, quantities: Map<Long, Int>? = null): Long {
        val response = account.api.post(
            path = "/api/v1/orders/$orderId/cancel",
            body = mapOf("quantities" to quantities),
        )
        response.status shouldBe 200
        return (response.map["refund"] as Number).toLong()
    }

    fun itemIds(account: Account, orderId: Long): List<Long> {
        val items = account.api.get("/api/v1/orders/$orderId").map["items"] as List<*>
        return items.map { item -> ((item as Map<*, *>)["itemId"] as Number).toLong() }
    }
}
