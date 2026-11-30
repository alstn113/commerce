package com.commerce.system.support.acceptance

import com.commerce.system.support.AbstractAcceptanceTest
import io.kotest.matchers.shouldBe

class CartSteps(private val acceptanceTest: AbstractAcceptanceTest) {
    fun add(userId: Long, productId: Long, quantity: Int) {
        val response = acceptanceTest.orderApi.asUser(userId).post(
            path = "/api/v1/cart/items/${acceptanceTest.skuOf(productId)}",
            body = mapOf("quantity" to quantity),
        )
        response.status shouldBe 200
    }
}
