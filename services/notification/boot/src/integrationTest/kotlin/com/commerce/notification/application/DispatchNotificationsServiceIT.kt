package com.commerce.notification.application

import com.commerce.notification.NotificationIntegrationTest
import com.commerce.support.TestClock
import com.commerce.support.eventually
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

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
        notificationStatus(claimed).single().second shouldBe "ACCEPTED"
        val providerId = notificationDatabase
            .sql(
                "SELECT provider_message_id FROM notifications WHERE order_id = ? AND provider_accepted_at IS NOT NULL",
            ).param(claimed)
            .query(String::class.java)
            .single()
        fakeMessageVendorClient.sent.single() shouldBe providerId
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

    @Test
    fun `첫 워커가 업체 응답을 기다리는 동안 다른 워커는 남은 알림만 발송한다`() {
        val requests = DispatchNotificationsService.BATCH_SIZE + 1
        val events = (1L..requests.toLong()).associateWith { orderId -> paidEvent(orderId) }
        for ((orderId, payload) in events) {
            publish(orderId = orderId, payload = payload)
        }
        publish(orderId = 1, payload = checkNotNull(events[1]))
        eventually {
            countNotifications("PENDING") shouldBe requests
        }

        val sending = CountDownLatch(1)
        val release = CountDownLatch(1)
        val first = AtomicBoolean(true)
        fakeMessageVendorClient.beforeSend = {
            if (first.compareAndSet(true, false)) {
                sending.countDown()
                check(release.await(10, TimeUnit.SECONDS))
            }
        }

        Executors.newFixedThreadPool(2).use { workers ->
            val older = workers.submit<Int> { dispatchNotificationsService() }
            try {
                sending.await(10, TimeUnit.SECONDS) shouldBe true
                workers.submit<Int> { dispatchNotificationsService() }.get(10, TimeUnit.SECONDS) shouldBe 1
                countNotifications("ACCEPTED") shouldBe 1
                fakeMessageVendorClient.sent.size shouldBe 1
            } finally {
                release.countDown()
            }
            older.get(10, TimeUnit.SECONDS) shouldBe DispatchNotificationsService.BATCH_SIZE
        }

        countNotifications("ACCEPTED") shouldBe requests
        fakeMessageVendorClient.sent.size shouldBe requests
    }

    private fun countNotifications(status: String): Int {
        return notificationDatabase
            .sql("SELECT COUNT(*) FROM notifications WHERE status = ?")
            .param(status)
            .query(Int::class.java)
            .single()
    }
}
