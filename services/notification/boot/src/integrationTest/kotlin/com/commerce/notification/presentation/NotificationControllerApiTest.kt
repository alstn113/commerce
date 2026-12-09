package com.commerce.notification.presentation

import com.commerce.notification.NotificationIntegrationTest
import com.commerce.support.TestJwt
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class NotificationControllerApiTest : NotificationIntegrationTest() {
    private fun insertNotification(userId: Long, orderId: Long) {
        notificationDatabase
            .sql(
                """
                INSERT INTO notifications
                    (event_id, user_id, order_id, event_type, message, status, next_attempt_at, occurred_at)
                VALUES (UUID(), ?, ?, 'ORDER_PAID', 'paid', 'ACCEPTED', NOW(6), NOW(6))
                """.trimIndent(),
            ).params(userId, orderId)
            .update()
    }

    @Test
    fun `토큰 없이 알림 목록을 보면 401과 UNAUTHORIZED를 준다`() {
        val response = notificationApi.get("/api/v1/users/me/notifications")
        response.status shouldBe 401
        response.map["code"] shouldBe "UNAUTHORIZED"
    }

    @Test
    fun `알림 목록은 토큰의 사용자 것만 준다`() {
        insertNotification(userId = 1, orderId = 10)
        insertNotification(userId = 2, orderId = 20)

        val response = notificationApi
            .withToken(TestJwt.token(userId = 1))
            .withHeader("X-User-Id", "2")
            .get("/api/v1/users/me/notifications")

        response.status shouldBe 200
        val notification = (response.body as List<*>).single() as Map<*, *>
        (notification["orderId"] as Number).toLong() shouldBe 10L
        notification["type"] shouldBe "ORDER_PAID"
        notification["status"] shouldBe "SENT"
    }
}
