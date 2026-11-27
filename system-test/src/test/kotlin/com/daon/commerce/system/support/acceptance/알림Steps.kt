package com.daon.commerce.system.support.acceptance

import com.daon.commerce.system.support.AbstractAcceptanceTest
import io.kotest.matchers.shouldBe

class 알림Steps(private val acceptanceTest: AbstractAcceptanceTest) {
    @Suppress("UNCHECKED_CAST")
    fun 목록(사용자: Long): List<Map<String, Any?>> {
        return acceptanceTest.notificationApi.asUser(사용자).get("/users/me/notifications").body as List<Map<String, Any?>>
    }

    fun 받을_때까지_기다려_보낸다(
        주문ID: Long,
        개수: Int,
    ) {
        acceptanceTest.eventually { acceptanceTest.inbox(주문ID).size shouldBe 개수 }
        acceptanceTest.dispatchNotificationsService() shouldBe 개수
    }
}
