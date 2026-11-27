package com.daon.commerce.catalog.ranking.domain

import java.time.Duration
import java.time.Instant

data class PopularSnapshot(
    val builtAt: Instant,
    val softUntil: Instant,
    val items: List<PopularProduct>,
) {
    fun isFreshAt(now: Instant): Boolean {
        return now.isBefore(softUntil)
    }

    fun servableUntil(hardTtl: Duration): Instant {
        return builtAt.plus(hardTtl)
    }

    fun isServableAt(
        now: Instant,
        hardTtl: Duration,
    ): Boolean {
        return now.isBefore(servableUntil(hardTtl))
    }
}
