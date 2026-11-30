package com.commerce.catalog.ranking.application

import com.commerce.catalog.ranking.domain.RankingLockName
import java.time.Duration

interface RankingLock {
    fun acquire(name: RankingLockName, ttl: Duration): String?

    fun release(name: RankingLockName, token: String)
}
