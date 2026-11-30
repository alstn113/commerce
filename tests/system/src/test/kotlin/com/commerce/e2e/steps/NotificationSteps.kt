package com.commerce.e2e.steps

import io.kotest.matchers.shouldBe

class NotificationSteps {
    fun list(account: Account): List<Map<String, Any?>> {
        val response = account.api.get("/api/v1/users/me/notifications")
        response.status shouldBe 200
        @Suppress("UNCHECKED_CAST")
        return response.body as List<Map<String, Any?>>
    }
}
