package com.commerce.support

import io.kotest.assertions.withClue
import io.kotest.matchers.shouldBe
import org.springframework.security.oauth2.jwt.JwtClaimsSet
import java.time.Duration
import java.time.Instant

object AccessTokenRejection {
    fun assertRejected(http: Http, path: String, sign: (JwtClaimsSet) -> String) {
        val rejected = mapOf(
            "만료" to TestJwt.claims(
                issuedAt = Instant.now().minus(Duration.ofHours(1)),
                expiresAt = Instant.now().minus(Duration.ofMinutes(5)),
            ),
            "exp 없음" to TestJwt.claims(expiresAt = null),
            "sub 없음" to TestJwt.claims(subject = null),
            "음수 sub" to TestJwt.claims(subject = "-1"),
            "0인 sub" to TestJwt.claims(subject = "0"),
            "문자 sub" to TestJwt.claims(subject = "abc"),
            "앞에 0이 붙은 sub" to TestJwt.claims(subject = "01"),
            "다른 발급자" to TestJwt.claims(issuer = "http://other-issuer"),
        )
        rejected.forEach { (reason, claimsSet) ->
            withClue(reason) {
                val response = http.withToken(sign(claimsSet)).get(path)
                response.status shouldBe 401
                response.map["code"] shouldBe "UNAUTHORIZED"
            }
        }
    }
}
