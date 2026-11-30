package com.commerce.e2e.steps

import io.kotest.matchers.shouldBe

class CartSteps {
    fun add(account: Account, product: Product, quantity: Int) {
        val response = account.api.post(
            path = "/api/v1/cart/items/${product.skuId}",
            body = mapOf("quantity" to quantity),
        )
        response.status shouldBe 200
    }
}
