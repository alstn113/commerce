package com.daon.commerce.notification.domain

import java.time.Duration
import java.time.Instant

class RetryPolicy(private val maxAttempts: Int) {
    fun afterFailure(attemptsSoFar: Int): NotificationStatus {
        if (attemptsSoFar + 1 >= maxAttempts) {
            return NotificationStatus.DEAD
        }
        return NotificationStatus.PENDING
    }

    companion object {
        val EXPIRY: Duration = Duration.ofMinutes(30)
        private const val MAX_BACKOFF_EXPONENT = 6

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
}
