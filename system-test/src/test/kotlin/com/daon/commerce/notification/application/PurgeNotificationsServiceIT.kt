package com.daon.commerce.notification.application

import com.daon.commerce.system.support.AbstractIntegrationTest
import com.daon.commerce.system.support.Env
import com.daon.commerce.system.support.TestClock
import com.daon.commerce.system.support.toTimestamp
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.UUID

class PurgeNotificationsServiceIT : AbstractIntegrationTest() {
    private val notificationDb = Env.notificationDatabase

    private fun count(sql: String): Int {
        return notificationDb.sql(sql).query(Int::class.java).single()
    }

    private fun insertInboxAndNotification(
        daysAgo: Long,
        status: String,
    ) {
        val at = TestClock.instant().minus(Duration.ofDays(daysAgo)).toTimestamp()
        val eventId = UUID.randomUUID().toString()
        notificationDb.sql(
            """
            INSERT INTO inbox(event_id, order_id, type, occurred_at, received_at)
            VALUES (?, 1, 'ORDER_PAID', ?, ?)
            """,
        ).params(eventId, at, at).update()
        notificationDb.sql(
            """
            INSERT INTO notifications(event_id, user_id, order_id, type, message, status, next_attempt_at)
            VALUES (?, 1, 1, 'ORDER_PAID', 'm', ?, ?)
            """,
        ).params(eventId, status, at).update()
    }

    @Test
    fun `오래된 수신함과 끝난 알림만 지우고 보낼 알림은 남긴다`() {
        insertInboxAndNotification(daysAgo = 100, status = "SENT")
        insertInboxAndNotification(daysAgo = 100, status = "PENDING")
        insertInboxAndNotification(daysAgo = 20, status = "DEAD")
        insertInboxAndNotification(daysAgo = 1, status = "SENT")

        Env.notificationApp.getBean(PurgeNotificationsService::class.java)()

        count("SELECT COUNT(*) FROM inbox") shouldBe 2
        notificationDb.sql("SELECT status FROM notifications ORDER BY id")
            .query(String::class.java)
            .list() shouldBe listOf("PENDING", "DEAD", "SENT")
    }
}
