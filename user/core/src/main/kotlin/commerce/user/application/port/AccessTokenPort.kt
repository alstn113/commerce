package commerce.user.application.port

import commerce.user.application.dto.AccessTokenResult
import java.time.Instant

interface AccessTokenPort {
    fun issue(
        userId: Long,
        issuedAt: Instant,
    ): AccessTokenResult
}
