package com.daon.commerce.notification.application

import com.daon.commerce.system.support.AbstractIntegrationTest
import com.daon.commerce.system.support.TestClock
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Duration

class DispatchNotificationsServiceIT : AbstractIntegrationTest() {

    @Test
    fun `업체 장애 중에도 받기는 계속하고 한도를 넘긴 알림은 DEAD로 옮긴다`() {
        val orderId = orderOf(1, product(20_000) to 1)
        pay(orderId, 1)
        fakeMessageVendorClient.down = true
        relayOrderEventsService()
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
