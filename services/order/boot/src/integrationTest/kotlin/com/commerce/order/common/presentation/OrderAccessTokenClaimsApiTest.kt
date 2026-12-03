package com.commerce.order.common.presentation

import com.commerce.order.OrderIntegrationTest
import com.commerce.support.AccessTokenRejection
import com.commerce.support.TestJwt
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class OrderAccessTokenClaimsApiTest : OrderIntegrationTest() {
    @Test
    fun `주문 서비스는 만료·sub 없음·음수·문자·0인 sub·exp 없음·다른 발급자 토큰을 401로 거절한다`() {
        AccessTokenRejection.assertRejected(
            http = orderApi,
            path = "/api/v1/cart",
            sign = TestJwt::signed,
        )
    }

    @Test
    fun `같은 방식으로 만든 올바른 토큰은 주문 서비스가 받는다`() {
        orderApi
            .withToken(TestJwt.signed(TestJwt.claims()))
            .get("/api/v1/cart")
            .status shouldBe 200
    }
}
