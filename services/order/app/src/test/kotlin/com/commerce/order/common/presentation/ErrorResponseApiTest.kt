package com.commerce.order.common.presentation

import com.commerce.order.OrderIntegrationTest
import com.commerce.order.config.InternalServiceAuthorizationManager.Companion.INTERNAL_SERVICE_TOKEN_HEADER
import com.commerce.support.InternalService
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class ErrorResponseApiTest : OrderIntegrationTest() {
    @Test
    fun `없는 경로 틀린 메서드 깨진 JSON은 서비스 오류 계약의 본문을 준다`() {
        val user = orderApi.asUser(1)

        val notFound = user.get("/api/v1/none")
        notFound.status shouldBe 404
        notFound.body shouldBe mapOf("code" to "NOT_FOUND")

        val wrongMethod = user.put("/api/v1/orders", mapOf("skuIds" to listOf(1)))
        wrongMethod.status shouldBe 405
        wrongMethod.body shouldBe mapOf("code" to "METHOD_NOT_ALLOWED")

        val malformed = user.post("/api/v1/checkouts", "{")
        malformed.status shouldBe 400
        malformed.body shouldBe mapOf("code" to "BAD_REQUEST")
    }

    @Test
    fun `내부 경로의 오류도 같은 본문이다`() {
        val internal = orderApi.withHeader(INTERNAL_SERVICE_TOKEN_HEADER, InternalService.TOKEN)

        val notFound = internal.get("/internal/v1/none")
        notFound.status shouldBe 404
        notFound.body shouldBe mapOf("code" to "NOT_FOUND")

        val invalid = internal.get("/internal/v1/products?ids=abc")
        invalid.status shouldBe 400
        invalid.map["code"] shouldBe "BAD_REQUEST"
    }
}
