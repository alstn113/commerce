package com.commerce.catalog.ranking.application

import java.time.Duration

interface RankingLock {
    fun acquire(ttl: Duration): String?

    fun release(token: String)
}
