package com.daon.commerce.display.viewing.domain

import java.time.Duration
import java.time.Instant

data class ClockSample(val sentAt: Instant, val receivedAt: Instant, val databaseNow: Instant) {
    fun nearestOffset(): Duration {
        val lowest = Duration.between(databaseNow, sentAt)
        val highest = Duration.between(databaseNow, receivedAt)
        return when {
            lowest.isPositive -> lowest
            highest.isNegative -> highest
            else -> Duration.ZERO
        }
    }
}
