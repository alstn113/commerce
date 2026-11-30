package com.commerce.user

import com.commerce.support.OpenApiSnapshot
import com.commerce.user.application.AccessTokenIssuer
import com.commerce.user.domain.UserRole
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.time.Instant

class OpenApiSnapshotIT : UserIntegrationTest() {
    @Autowired lateinit var accessTokenIssuer: AccessTokenIssuer

    @Test
    fun `서비스의 OpenAPI 문서는 커밋한 스냅샷과 같다`() {
        val adminToken = accessTokenIssuer
            .issue(
                userId = 1,
                role = UserRole.ADMIN,
                issuedAt = Instant.now(),
            ).accessToken

        OpenApiSnapshot.verify(service = "user", response = userApi.withToken(adminToken).get(API_DOCS_PATH))
    }

    @Test
    fun `인증 없이는 OpenAPI 문서를 받을 수 없다`() {
        userApi.get(API_DOCS_PATH).status shouldBe 401
    }

    companion object {
        private const val API_DOCS_PATH = "/v3/api-docs"
    }
}
