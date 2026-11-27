package com.daon.commerce.system.support

import com.daon.commerce.user.application.port.AccessTokenPort
import com.daon.commerce.user.domain.UserRole
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm
import org.springframework.security.oauth2.jwt.JwsHeader
import org.springframework.security.oauth2.jwt.JwtClaimsSet
import org.springframework.security.oauth2.jwt.JwtEncoder
import org.springframework.security.oauth2.jwt.JwtEncoderParameters
import java.time.Clock
import java.time.Instant

object TestTokens {
    const val ADMIN_USER_ID = 900_000_000L

    private val systemClock = Clock.systemUTC()

    fun issue(
        userId: Long,
        role: UserRole = UserRole.USER,
        issuedAt: Instant = systemClock.instant(),
    ): String {
        return Env.userApp
            .getBean(AccessTokenPort::class.java)
            .issue(
                userId = userId,
                role = role,
                issuedAt = issuedAt,
            ).accessToken
    }

    fun admin(): String {
        return issue(
            userId = ADMIN_USER_ID,
            role = UserRole.ADMIN,
        )
    }

    fun signed(claims: JwtClaimsSet): String {
        val header = JwsHeader.with(SignatureAlgorithm.RS256).build()
        return Env.userApp
            .getBean(JwtEncoder::class.java)
            .encode(JwtEncoderParameters.from(header, claims))
            .tokenValue
    }
}
