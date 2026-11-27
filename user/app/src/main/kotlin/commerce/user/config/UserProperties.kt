package commerce.user.config

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

@ConfigurationProperties("user")
data class UserProperties(
    val tokenIssuer: String,
    val accessTokenTtl: Duration,
    val signingKey: String? = null,
)
