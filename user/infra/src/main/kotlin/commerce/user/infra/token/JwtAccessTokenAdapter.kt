package commerce.user.infra.token

import commerce.user.application.dto.AccessTokenResult
import commerce.user.application.port.AccessTokenPort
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
        issuedAt: Instant,
    ): AccessTokenResult {
        val claims = JwtClaimsSet
            .builder()
            .issuer(issuer)
            .subject(userId.toString())
            .issuedAt(issuedAt)
            .expiresAt(issuedAt.plus(timeToLive))
            .build()
        val header = JwsHeader.with(SignatureAlgorithm.RS256).build()
        val jwt = jwtEncoder.encode(JwtEncoderParameters.from(header, claims))
        return AccessTokenResult(
            accessToken = jwt.tokenValue,
            expiresInSeconds = timeToLive.toSeconds(),
        )
    }
}
