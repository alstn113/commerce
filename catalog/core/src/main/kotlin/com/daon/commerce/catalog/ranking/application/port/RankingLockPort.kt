package com.daon.commerce.catalog.ranking.application.port

import com.daon.commerce.catalog.ranking.domain.RankingLockName
import java.time.Duration

interface RankingLockPort {
    fun acquire(
        name: RankingLockName,
        ttl: Duration,
    ): String?

    fun release(
        name: RankingLockName,
        token: String,
    )
}
