package com.commerce.user.presentation

import com.commerce.support.AccessTokenRejection
import com.commerce.support.TestJwt
import com.commerce.user.UserIntegrationTest
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm
import org.springframework.security.oauth2.jwt.JwsHeader
import org.springframework.security.oauth2.jwt.JwtClaimsSet
import org.springframework.security.oauth2.jwt.JwtEncoder
import org.springframework.security.oauth2.jwt.JwtEncoderParameters

class UserAccessTokenClaimsApiTest : UserIntegrationTest() {
    @Autowired lateinit var jwtEncoder: JwtEncoder

    private fun signed(claims: JwtClaimsSet): String {
        val header = JwsHeader.with(SignatureAlgorithm.RS256).build()
        return jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).tokenValue
    }

    @Test
    fun `만료·sub 없음·음수·문자·0인 sub·exp 없음·다른 발급자 토큰을 401로 거절한다`() {
        AccessTokenRejection.assertRejected(
            http = userApi,
            path = "/api/v1/users/me",
            sign = this::signed,
        )
    }

    @Test
    fun `발급자와 sub와 exp가 올바른 토큰은 받는다`() {
        userDatabase
            .sql("INSERT INTO users (id, email, password_hash, name, created_at) VALUES (1, 'a@b.c', 'x', 'n', NOW())")
            .update()

        userApi.withToken(signed(TestJwt.claims())).get("/api/v1/users/me").status shouldBe 200
    }
}
