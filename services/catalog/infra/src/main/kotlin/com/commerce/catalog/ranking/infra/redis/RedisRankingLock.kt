package com.commerce.catalog.ranking.infra.redis

import com.commerce.catalog.ranking.application.RankingLock
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.stereotype.Component
import java.time.Duration
import java.util.UUID

@Component
class RedisRankingLock(private val stringRedisTemplate: StringRedisTemplate) : RankingLock {
    override fun acquire(ttl: Duration): String? {
        val token = UUID.randomUUID().toString()
        val acquired = stringRedisTemplate.opsForValue().setIfAbsent(RankingKeys.LOCK, token, ttl)
        return if (acquired == true) token else null
    }

    override fun release(token: String) {
        stringRedisTemplate.execute(LuaScripts.releaseLock, listOf(RankingKeys.LOCK), token)
    }
}
