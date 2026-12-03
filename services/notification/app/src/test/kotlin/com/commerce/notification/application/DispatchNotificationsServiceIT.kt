package com.commerce.notification.application

import com.commerce.notification.NotificationIntegrationTest
import com.commerce.support.TestClock
import com.commerce.support.eventually
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Duration

class DispatchNotificationsServiceIT : NotificationIntegrationTest() {
    @Test
    fun `접수 응답이 유실되면 인앱 기록을 남기고 메일을 자동 재전송하지 않는다`() {
        val orderId = 13L
        publish(orderId = orderId, payload = paidEvent(orderId))
        eventually { inbox(orderId).size shouldBe 1 }
        fakeMessageVendorClient.loseResponse = true

        dispatchNotificationsService()
        TestClock.advance(Duration.ofMinutes(2))
        dispatchNotificationsService()

        notificationStatus(orderId).single().second shouldBe "UNKNOWN"
        fakeMessageVendorClient.sent.size shouldBe 1
    }

    @Test
    fun `만료된 묶음 임대는 회수하지만 업체에 보냈을 수 있는 행은 결과 미확정으로 닫는다`() {
        val started = 7L
        val claimed = 9L
        for (id in listOf(started, claimed)) {
            publish(orderId = id, payload = paidEvent(id))
        }
        eventually { notificationStatus(claimed).size shouldBe 1 }
        eventually { notificationStatus(started).size shouldBe 1 }
        for ((id, state) in mapOf(started to "SENDING", claimed to "CLAIMED")) {
            notificationDatabase
                .sql("UPDATE notifications SET status = ?, lease_token = 'lost', lease_until = ? WHERE order_id = ?")
                .param(state)
                .param(java.sql.Timestamp.from(TestClock.instant().minusSeconds(1)))
                .param(id)
                .update()
        }

        repeat(2) { dispatchNotificationsService() }

        notificationStatus(started).single().second shouldBe "UNKNOWN"
        notificationStatus(claimed).single().second shouldBe "SENT"
        val providerId = notificationDatabase
            .sql("SELECT provider_message_id FROM notifications WHERE order_id = ?")
            .param(claimed)
            .query(String::class.java)
            .single()
        fakeMessageVendorClient.sent.single() shouldBe providerId
    }

    @Test
    fun `사건 시각이 없는 기존 행도 24시간 뒤에는 발송하지 않는다`() {
        val orderId = 11L
        publish(orderId = orderId, payload = paidEvent(orderId))
        eventually { inbox(orderId).size shouldBe 1 }
        notificationDatabase
            .sql(
                "UPDATE notifications SET occurred_at = NULL WHERE order_id = ?",
            ).param(orderId)
            .update()
        TestClock.advance(Duration.ofHours(24))

        dispatchNotificationsService()

        notificationStatus(orderId).single().second shouldBe "DEAD"
        fakeMessageVendorClient.sent.size shouldBe 0
    }

    @Test
    fun `업체 장애 중에도 받기는 계속하고 한도를 넘긴 알림은 DEAD로 옮긴다`() {
        val orderId = 1L
        fakeMessageVendorClient.down = true
        publish(orderId = orderId, payload = paidEvent(orderId))
        eventually {
            inbox(orderId).size shouldBe 1
        }

        repeat(4) {
            dispatchNotificationsService()
            TestClock.advance(Duration.ofMinutes(2))
        }
        notificationStatus(orderId).single().second shouldBe "PENDING"

        dispatchNotificationsService()
        notificationStatus(orderId).single().second shouldBe "DEAD"
    }
}
