package com.daon.commerce.system.support.acceptance

import com.daon.commerce.system.support.AbstractAcceptanceTest
import io.kotest.matchers.shouldBe

class 장바구니Steps(private val acceptanceTest: AbstractAcceptanceTest) {
    fun 담는다(
        사용자: Long,
        상품ID: Long,
        수량: Int,
    ) {
        val response = acceptanceTest.orderApi.asUser(사용자).post(
            path = "/cart/items/$상품ID",
            body = mapOf("quantity" to 수량),
        )
        response.status shouldBe 200
    }
}
