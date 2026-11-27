package commerce.system.support

import commerce.user.application.port.AccessTokenPort
import java.time.Clock
import java.time.Instant

object TestTokens {
    private val systemClock = Clock.systemUTC()

    fun issue(
        userId: Long,
        issuedAt: Instant = systemClock.instant(),
    ): String {
        return Env.userApp
            .getBean(AccessTokenPort::class.java)
            .issue(
                userId = userId,
                issuedAt = issuedAt,
            ).accessToken
    }
}
