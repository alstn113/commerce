package com.commerce.user.presentation

import com.commerce.system.support.AbstractApiTest
import com.commerce.system.support.Env
import com.commerce.system.support.Http
import com.commerce.system.support.TestTokens
import io.kotest.assertions.withClue
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.security.oauth2.jwt.JwtClaimsSet
import java.time.Duration
import java.time.Instant

class AccessTokenClaimsApiTest : AbstractApiTest() {
    private val issuer: String by lazy { Env.userApp.environment.getRequiredProperty("user.token-issuer") }

    private fun claims(
        subject: String? = "1",
        issuer: String = this.issuer,
        issuedAt: Instant = Instant.now().minus(Duration.ofMinutes(1)),
        expiresAt: Instant? = Instant.now().plus(Duration.ofMinutes(5)),
    ): JwtClaimsSet {
        val builder = JwtClaimsSet
            .builder()
            .issuer(issuer)
            .issuedAt(issuedAt)
            .claim("roles", listOf("USER"))
        if (subject != null) {
            builder.subject(subject)
        }
        if (expiresAt != null) {
            builder.expiresAt(expiresAt)
        }
        return builder.build()
    }

    private fun protectedEndpoints(): Map<String, Pair<Http, String>> {
        return mapOf(
            "user" to (userApi to "/api/v1/users/me"),
            "order" to (orderApi to "/api/v1/cart"),
            "coupon" to (couponApi to "/api/v1/users/me/coupons"),
            "notification" to (notificationApi to "/api/v1/users/me/notifications"),
        )
    }

    @Test
    fun `네 서비스 모두 만료·sub 없음·음수·문자·0인 sub·exp 없음·다른 발급자 토큰을 401로 거절한다`() {
        val rejected = mapOf(
            "만료" to claims(
                issuedAt = Instant.now().minus(Duration.ofHours(1)),
                expiresAt = Instant.now().minus(Duration.ofMinutes(5)),
            ),
            "exp 없음" to claims(expiresAt = null),
            "sub 없음" to claims(subject = null),
            "음수 sub" to claims(subject = "-1"),
            "0인 sub" to claims(subject = "0"),
            "문자 sub" to claims(subject = "abc"),
            "앞에 0이 붙은 sub" to claims(subject = "01"),
            "다른 발급자" to claims(issuer = "http://other-issuer"),
        )
        protectedEndpoints().forEach { (service, endpoint) ->
            val (http, path) = endpoint
            rejected.forEach { (reason, claimsSet) ->
                withClue("$service $reason") {
                    val response = http.withToken(TestTokens.signed(claimsSet)).get(path)
                    response.status shouldBe 401
                    response.map["code"] shouldBe "UNAUTHORIZED"
                }
            }
        }
    }

    @Test
    fun `같은 방식으로 만든 올바른 토큰은 네 서비스가 모두 받는다`() {
        Env.userDatabase
            .sql("INSERT INTO users (id, email, password_hash, name, created_at) VALUES (1, 'a@b.c', 'x', 'n', NOW())")
            .update()
        protectedEndpoints().forEach { (service, endpoint) ->
            val (http, path) = endpoint
            withClue(service) {
                http.withToken(TestTokens.signed(claims())).get(path).status shouldBe 200
            }
        }
    }
}
