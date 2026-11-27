package com.daon.commerce.order.product.presentation

import com.daon.commerce.system.support.AbstractApiTest
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class ProductControllerApiTest : AbstractApiTest() {
    @Test
    fun `상품은 관리자만 만들고 일반 사용자는 403과 FORBIDDEN을 받는다`() {
        val body = mapOf("name" to "상품", "price" to 10_000, "stock" to 5)
        val byUser = orderApi.asUser(1).post(path = "/products", body = body)
        byUser.status shouldBe 403
        byUser.map["code"] shouldBe "FORBIDDEN"
        val byAdmin = orderApi.asAdmin().post(path = "/products", body = body)
        byAdmin.status shouldBe 200
        stock((byAdmin.map["productId"] as Number).toLong()) shouldBe 5
    }
}
