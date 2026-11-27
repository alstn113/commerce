package com.daon.commerce.system.support.acceptance

import com.daon.commerce.system.support.AbstractAcceptanceTest
import io.kotest.matchers.shouldBe

class CartSteps(private val acceptanceTest: AbstractAcceptanceTest) {
    fun add(
        userId: Long,
        productId: Long,
        quantity: Int,
    ) {
        val response = acceptanceTest.orderApi.asUser(userId).post(
            path = "/cart/items/$productId",
            body = mapOf("quantity" to quantity),
        )
        response.status shouldBe 200
    }
}
