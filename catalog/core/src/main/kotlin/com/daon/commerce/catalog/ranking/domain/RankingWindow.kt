package com.daon.commerce.catalog.ranking.domain

import java.time.Duration
import java.time.Instant

data class RankingWindow(
    val bucketDuration: Duration,
    val bucketCount: Int,
) {
    val bucketMillis: Long = bucketDuration.toMillis()

    init {
        require(bucketMillis > 0) { "bucketDuration은 1밀리초 이상이어야 합니다" }
        require(bucketCount >= 1) { "bucketCount는 1 이상이어야 합니다" }
    }

    fun bucketOf(instant: Instant): Long {
        return Math.floorDiv(instant.toEpochMilli(), bucketMillis)
    }

    fun bucketsAt(now: Instant): List<Long> {
        val current = bucketOf(now)
        return (current - bucketCount + 1..current).toList()
    }

    fun startOf(bucket: Long): Instant {
        return Instant.ofEpochMilli(bucket * bucketMillis)
    }

    fun endOf(bucket: Long): Instant {
        return startOf(bucket + 1)
    }

    fun expiresAt(bucket: Long): Instant {
        return startOf(bucket + bucketCount + 1)
    }

    fun totalDuration(): Duration {
        return bucketDuration.multipliedBy(bucketCount.toLong())
    }
}
