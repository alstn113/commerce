package com.daon.commerce.coupon.firstcome.domain

import java.time.Duration

data class WaitingRoomPolicy(
    val admitPerSecond: Int,
    val passFor: Duration,
) {
    fun etaSeconds(rank: Long): Long {
        return rank / admitPerSecond.coerceAtLeast(1)
    }

    fun pollAfterMillis(etaSeconds: Long): Long {
        return (etaSeconds * POLL_MILLIS_PER_ETA_SECOND).coerceIn(MIN_POLL_MILLIS, MAX_POLL_MILLIS)
    }

    fun passSeconds(remainingMillis: Long): Long {
        return (remainingMillis + MILLIS_PER_SECOND - 1) / MILLIS_PER_SECOND
    }

    companion object {
        private const val POLL_MILLIS_PER_ETA_SECOND = 500L
        private const val MIN_POLL_MILLIS = 1_000L
        private const val MAX_POLL_MILLIS = 10_000L
        private const val MILLIS_PER_SECOND = 1_000L
    }
}
