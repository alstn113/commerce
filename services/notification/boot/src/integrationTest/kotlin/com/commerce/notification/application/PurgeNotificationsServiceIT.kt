package com.commerce.notification.application

import com.commerce.notification.NotificationIntegrationTest
import com.commerce.support.TestClock
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.sql.Timestamp
import java.time.Duration
import java.util.UUID

class PurgeNotificationsServiceIT : NotificationIntegrationTest() {
    @Autowired lateinit var purgeNotificationsService: PurgeNotificationsService

    private fun count(sql: String): Int {
        return notificationDatabase.sql(sql).query(Int::class.java).single()
    }

    private fun insertInboxAndNotification(daysAgo: Long, status: String) {
        val at = Timestamp.from(TestClock.instant().minus(Duration.ofDays(daysAgo)))
        val eventId = UUID.randomUUID().toString()
        notificationDatabase
            .sql(
                """
            INSERT INTO inbox(event_id, order_id, event_type, occurred_at, received_at)
            VALUES (?, 1, 'ORDER_PAID', ?, ?)
            """,
            ).params(eventId, at, at)
            .update()
        notificationDatabase
            .sql(
                """
            INSERT INTO notifications(event_id, user_id, order_id, event_type, message, status, next_attempt_at, occurred_at)
            VALUES (?, 1, 1, 'ORDER_PAID', 'm', ?, ?, ?)
            """,
            ).params(eventId, status, at, at)
            .update()
    }

    @Test
    fun `오래된 수신함과 끝난 알림만 지우고 보낼 알림은 남긴다`() {
        insertInboxAndNotification(daysAgo = 100, status = "ACCEPTED")
        insertInboxAndNotification(daysAgo = 100, status = "PENDING")
        insertInboxAndNotification(daysAgo = 20, status = "DEAD")
        insertInboxAndNotification(daysAgo = 1, status = "ACCEPTED")

        purgeNotificationsService()

        count("SELECT COUNT(*) FROM inbox") shouldBe 2
        notificationDatabase
            .sql("SELECT status FROM notifications ORDER BY id")
            .query(String::class.java)
            .list() shouldBe listOf("PENDING", "DEAD", "ACCEPTED")
    }
}
