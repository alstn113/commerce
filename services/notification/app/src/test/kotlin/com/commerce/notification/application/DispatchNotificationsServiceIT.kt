package com.commerce.notification.application

import com.commerce.notification.NotificationIntegrationTest
import com.commerce.support.TestClock
import com.commerce.support.eventually
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Duration

class DispatchNotificationsServiceIT : NotificationIntegrationTest() {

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
