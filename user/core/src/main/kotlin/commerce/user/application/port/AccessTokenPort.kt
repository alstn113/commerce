package commerce.user.application.port

import commerce.user.application.dto.AccessTokenResult
import commerce.user.domain.UserRole
import java.time.Instant

interface AccessTokenPort {
    fun issue(
        userId: Long,
        role: UserRole,
        issuedAt: Instant,
    ): AccessTokenResult
}
