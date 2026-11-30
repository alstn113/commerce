package com.commerce.notification.presentation

import com.commerce.notification.NotificationIntegrationTest
import com.commerce.support.AccessTokenRejection
import com.commerce.support.TestJwt
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class NotificationAccessTokenClaimsApiTest : NotificationIntegrationTest() {
    @Test
    fun `만료·sub 없음·음수·문자·0인 sub·exp 없음·다른 발급자 토큰을 401로 거절한다`() {
        AccessTokenRejection.assertRejected(
            http = notificationApi,
            path = "/api/v1/users/me/notifications",
            sign = TestJwt::signed,
        )
    }

    @Test
    fun `발급자와 sub와 exp가 올바른 토큰은 받는다`() {
        notificationApi
            .withToken(TestJwt.signed(TestJwt.claims()))
            .get("/api/v1/users/me/notifications")
            .status shouldBe 200
    }
}
