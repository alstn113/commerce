package com.commerce.user.presentation

import com.commerce.user.UserIntegrationTest
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class ErrorResponseApiTest : UserIntegrationTest() {
    @Test
    fun `없는 경로 틀린 메서드 깨진 JSON은 서비스 오류 계약의 본문을 준다`() {
        val registered = userApi.post(
            path = "/api/v1/users",
            body = mapOf("email" to "buyer@example.com", "password" to "password-1234", "name" to "구매자"),
        )
        registered.status shouldBe 201
        val token = userApi
            .post(
                path = "/api/v1/auth/tokens",
                body = mapOf("email" to "buyer@example.com", "password" to "password-1234"),
            ).map["accessToken"] as String
        val authenticated = userApi.withToken(token)

        val notFound = authenticated.get("/api/v1/none")
        notFound.status shouldBe 404
        notFound.body shouldBe mapOf("code" to "NOT_FOUND")

        val wrongMethod = authenticated.delete("/api/v1/users/me")
        wrongMethod.status shouldBe 405
        wrongMethod.body shouldBe mapOf("code" to "METHOD_NOT_ALLOWED")

        val malformed = userApi.post(path = "/api/v1/users", body = "{")
        malformed.status shouldBe 400
        malformed.body shouldBe mapOf("code" to "BAD_REQUEST")
    }
}
