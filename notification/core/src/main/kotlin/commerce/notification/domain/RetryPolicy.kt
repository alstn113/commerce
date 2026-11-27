package commerce.notification.domain

import java.time.Duration
import java.time.Instant

object RetryPolicy {
    val EXPIRY: Duration = Duration.ofMinutes(30)
    private const val MAX_BACKOFF_EXPONENT = 6

    fun afterFailure(
        attemptsSoFar: Int,
        maxAttempts: Int,
    ): NotificationStatus {
        if (attemptsSoFar + 1 >= maxAttempts) {
            return NotificationStatus.DEAD
        }
        return NotificationStatus.PENDING
    }

    fun backoff(attemptsSoFar: Int): Duration {
        return Duration.ofSeconds(1L shl minOf(attemptsSoFar, MAX_BACKOFF_EXPONENT))
    }

    fun isExpired(
        occurredAt: Instant?,
        now: Instant,
    ): Boolean {
        if (occurredAt == null) {
            return false
        }
        return occurredAt.plus(EXPIRY).isBefore(now)
    }
}
