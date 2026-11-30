package com.commerce.system.support.acceptance

import com.commerce.system.support.AbstractAcceptanceTest
import io.kotest.matchers.shouldBe

class NotificationSteps(private val acceptanceTest: AbstractAcceptanceTest) {
    @Suppress("UNCHECKED_CAST")
    fun list(userId: Long): List<Map<String, Any?>> {
        return acceptanceTest.notificationApi
            .asUser(userId)
            .get("/api/v1/users/me/notifications")
            .body as List<Map<String, Any?>>
    }

    fun dispatchUntilReceived(orderId: Long, count: Int) {
        acceptanceTest.eventually { acceptanceTest.inbox(orderId).size shouldBe count }
        acceptanceTest.dispatchNotificationsService() shouldBe count
    }
}
