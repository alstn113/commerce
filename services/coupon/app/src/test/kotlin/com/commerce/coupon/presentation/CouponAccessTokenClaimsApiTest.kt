package com.commerce.coupon.presentation

import com.commerce.coupon.CouponIntegrationTest
import com.commerce.support.AccessTokenRejection
import com.commerce.support.TestJwt
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class CouponAccessTokenClaimsApiTest : CouponIntegrationTest() {
    @Test
    fun `만료·sub 없음·음수·문자·0인 sub·exp 없음·다른 발급자 토큰을 401로 거절한다`() {
        AccessTokenRejection.assertRejected(
            http = couponApi,
            path = "/api/v1/users/me/coupons",
            sign = TestJwt::signed,
        )
    }

    @Test
    fun `발급자와 sub와 exp가 올바른 토큰은 받는다`() {
        couponApi
            .withToken(TestJwt.signed(TestJwt.claims()))
            .get("/api/v1/users/me/coupons")
            .status shouldBe 200
    }
}
