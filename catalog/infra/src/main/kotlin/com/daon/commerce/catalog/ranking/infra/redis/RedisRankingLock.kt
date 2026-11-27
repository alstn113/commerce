package com.daon.commerce.catalog.ranking.infra.redis

import com.daon.commerce.catalog.ranking.application.port.RankingLockPort
import com.daon.commerce.catalog.ranking.domain.RankingLockName
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.stereotype.Component
import java.time.Duration
import java.util.UUID

@Component
class RedisRankingLock(private val stringRedisTemplate: StringRedisTemplate) : RankingLockPort {
    override fun acquire(
        name: RankingLockName,
        ttl: Duration,
    ): String? {
        val token = UUID.randomUUID().toString()
        val acquired = stringRedisTemplate.opsForValue().setIfAbsent(RankingKeys.lock(name), token, ttl)
        return if (acquired == true) token else null
    }

    override fun release(
        name: RankingLockName,
        token: String,
    ) {
        stringRedisTemplate.execute(LuaScripts.releaseLock, listOf(RankingKeys.lock(name)), token)
    }
}
