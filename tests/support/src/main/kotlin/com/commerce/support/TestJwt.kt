package com.commerce.support

import com.nimbusds.jose.jwk.JWKSet
import com.nimbusds.jose.jwk.RSAKey
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator
import com.nimbusds.jose.jwk.source.ImmutableJWKSet
import com.nimbusds.jose.proc.SecurityContext
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm
import org.springframework.security.oauth2.jwt.JwsHeader
import org.springframework.security.oauth2.jwt.JwtClaimsSet
import org.springframework.security.oauth2.jwt.JwtEncoderParameters
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder
import java.time.Duration
import java.time.Instant

object TestJwt {
    const val ISSUER = "http://user-service"
    const val ADMIN_USER_ID = 900_000_000L
    val timeToLive: Duration = Duration.ofMinutes(15)

    private const val KEY_BITS = 2048
    private val signingKey: RSAKey = RSAKeyGenerator(KEY_BITS).keyIDFromThumbprint(true).generate()
    private val jwtEncoder = NimbusJwtEncoder(ImmutableJWKSet<SecurityContext>(JWKSet(signingKey)))

    val jwks: String = JWKSet(signingKey).toPublicJWKSet().toString()

    fun token(userId: Long, role: String = "USER"): String {
        return signed(
            claims(
                subject = userId.toString(),
                roles = listOf(role),
            ),
        )
    }

    fun admin(): String {
        return token(userId = ADMIN_USER_ID, role = "ADMIN")
    }

    fun claims(
        subject: String? = "1",
        issuer: String = ISSUER,
        issuedAt: Instant = Instant.now(),
        expiresAt: Instant? = issuedAt.plus(timeToLive),
        roles: List<String> = listOf("USER"),
    ): JwtClaimsSet {
        val builder = JwtClaimsSet
            .builder()
            .issuer(issuer)
            .issuedAt(issuedAt)
            .claim("roles", roles)
        if (subject != null) {
            builder.subject(subject)
        }
        if (expiresAt != null) {
            builder.expiresAt(expiresAt)
        }
        return builder.build()
    }

    fun signed(claims: JwtClaimsSet): String {
        val header = JwsHeader.with(SignatureAlgorithm.RS256).build()
        return jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).tokenValue
    }
}
