package com.commerce.notification

import com.commerce.support.OpenApiSnapshot
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class OpenApiSnapshotIT : NotificationIntegrationTest() {
    @Test
    fun `서비스의 OpenAPI 문서는 커밋한 스냅샷과 같다`() {
        OpenApiSnapshot.verify(service = "notification", response = notificationApi.asAdmin().get(API_DOCS_PATH))
    }

    @Test
    fun `인증 없이는 OpenAPI 문서를 받을 수 없다`() {
        notificationApi.get(API_DOCS_PATH).status shouldBe 401
    }

    companion object {
        private const val API_DOCS_PATH = "/v3/api-docs"
    }
}
