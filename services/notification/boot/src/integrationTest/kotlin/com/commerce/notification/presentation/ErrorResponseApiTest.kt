package com.commerce.notification.presentation

import com.commerce.notification.NotificationIntegrationTest
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class ErrorResponseApiTest : NotificationIntegrationTest() {
    @Test
    fun `없는 경로와 틀린 메서드는 서비스 오류 계약의 본문을 준다`() {
        val user = notificationApi.asUser(1)

        val notFound = user.get("/api/v1/users/me/none")
        notFound.status shouldBe 404
        notFound.body shouldBe mapOf("code" to "NOT_FOUND")

        val wrongMethod = user.post("/api/v1/users/me/notifications", mapOf("a" to 1))
        wrongMethod.status shouldBe 405
        wrongMethod.body shouldBe mapOf("code" to "METHOD_NOT_ALLOWED")
    }
}
