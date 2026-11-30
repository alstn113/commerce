package com.commerce.display.common.presentation

import com.commerce.display.DisplayIntegrationTest
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class ErrorResponseApiTest : DisplayIntegrationTest() {
    @Test
    fun `없는 경로 틀린 메서드 깨진 JSON은 서비스 오류 계약의 본문을 준다`() {
        val notFound = adminApi.get("/api/v1/display/admin/none")
        notFound.status shouldBe 404
        notFound.body shouldBe mapOf("code" to "NOT_FOUND")

        val wrongMethod = adminApi.patch("/api/v1/display/admin/exhibitions", mapOf("title" to "제목"))
        wrongMethod.status shouldBe 405
        wrongMethod.body shouldBe mapOf("code" to "METHOD_NOT_ALLOWED")

        val malformed = adminApi.post("/api/v1/display/admin/exhibitions", "{")
        malformed.status shouldBe 400
        malformed.body shouldBe mapOf("code" to "INVALID_EXHIBITION")
    }
}
