package com.daon.commerce.user.infra.token

import com.daon.commerce.user.application.dto.AccessTokenResult
import com.daon.commerce.user.application.port.AccessTokenPort
import com.daon.commerce.user.domain.UserRole
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm
import org.springframework.security.oauth2.jwt.JwsHeader
import org.springframework.security.oauth2.jwt.JwtClaimsSet
import org.springframework.security.oauth2.jwt.JwtEncoder
import org.springframework.security.oauth2.jwt.JwtEncoderParameters
import java.time.Duration
import java.time.Instant

class JwtAccessTokenAdapter(
    private val jwtEncoder: JwtEncoder,
    private val issuer: String,
    private val timeToLive: Duration,
) : AccessTokenPort {
    override fun issue(
        userId: Long,
        role: UserRole,
        issuedAt: Instant,
    ): AccessTokenResult {
        val claims = JwtClaimsSet
            .builder()
            .issuer(issuer)
            .subject(userId.toString())
            .issuedAt(issuedAt)
            .expiresAt(issuedAt.plus(timeToLive))
            .claim(ROLES_CLAIM, listOf(role.name))
            .build()
        val header = JwsHeader.with(SignatureAlgorithm.RS256).build()
        val jwt = jwtEncoder.encode(JwtEncoderParameters.from(header, claims))
        return AccessTokenResult(
            accessToken = jwt.tokenValue,
            expiresInSeconds = timeToLive.toSeconds(),
        )
    }

    companion object {
        const val ROLES_CLAIM = "roles"
    }
}
