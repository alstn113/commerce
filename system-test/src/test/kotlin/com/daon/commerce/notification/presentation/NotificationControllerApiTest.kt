package com.daon.commerce.notification.presentation

import com.daon.commerce.system.support.AbstractApiTest
import com.daon.commerce.system.support.Env
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class NotificationControllerApiTest : AbstractApiTest() {
    private fun insertNotification(
        userId: Long,
        orderId: Long,
    ) {
        Env.notificationDatabase
            .sql(
                """
                INSERT INTO notifications (event_id, user_id, order_id, type, message, status, next_attempt_at)
                VALUES (UUID(), ?, ?, 'ORDER_PAID', 'paid', 'SENT', NOW(6))
                """.trimIndent(),
            ).params(userId, orderId)
            .update()
    }

    @Test
    fun `토큰 없이 알림 목록을 보면 401과 UNAUTHORIZED를 준다`() {
        val response = notificationApi.get("/users/me/notifications")
        response.status shouldBe 401
        response.map["code"] shouldBe "UNAUTHORIZED"
    }

    @Test
    fun `알림 목록은 토큰의 사용자 것만 준다`() {
        insertNotification(userId = 1, orderId = 10)
        insertNotification(userId = 2, orderId = 20)

        val response = notificationApi.asUser(1).withHeader("X-User-Id", "2").get("/users/me/notifications")

        response.status shouldBe 200
        val orderIds = (response.body as List<*>).map { notification ->
            ((notification as Map<*, *>)["orderId"] as Number).toLong()
        }
        orderIds shouldBe listOf(10L)
    }
}
