package com.daon.commerce.catalog.ranking.infra.redis

import com.daon.commerce.catalog.ranking.infra.redis.config.RankingRedisProperties
import org.springframework.beans.factory.InitializingBean
import org.springframework.dao.DataAccessException
import org.springframework.data.redis.connection.RedisConnection
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory
import org.springframework.data.redis.core.RedisCallback
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.stereotype.Component

@Component
class RankingRedisGuard(
    private val lettuceConnectionFactory: LettuceConnectionFactory,
    private val stringRedisTemplate: StringRedisTemplate,
    private val rankingRedisProperties: RankingRedisProperties,
) : InitializingBean {
    override fun afterPropertiesSet() {
        check(!lettuceConnectionFactory.isRedisSentinelAware && !lettuceConnectionFactory.isClusterAware) {
            "랭킹 Redis는 단일 노드 접속만 지원합니다"
        }
        val rankingHost = lettuceConnectionFactory.hostName
        val rankingPort = lettuceConnectionFactory.port
        check(!isSameEndpoint(rankingHost, rankingPort)) {
            "랭킹 Redis($rankingHost:$rankingPort/${lettuceConnectionFactory.database})가 쿠폰 Redis와 같은 인스턴스를 가리킵니다"
        }
        if (rankingRedisProperties.requireNoeviction) {
            checkEvictionPolicy()
        }
    }

    private fun isSameEndpoint(
        rankingHost: String,
        rankingPort: Int,
    ): Boolean {
        return rankingPort == rankingRedisProperties.couponPort &&
            canonical(rankingHost) == canonical(rankingRedisProperties.couponHost)
    }

    private fun canonical(host: String): String {
        val lowered = host.trim().lowercase()
        return if (lowered in LOOPBACK_HOSTS) LOOPBACK else lowered
    }

    private fun checkEvictionPolicy() {
        val policy = try {
            stringRedisTemplate
                .execute(RedisCallback { connection: RedisConnection -> connection.serverCommands().info("memory") })
                ?.getProperty("maxmemory_policy")
        } catch (exception: DataAccessException) {
            throw IllegalStateException("랭킹 Redis의 maxmemory-policy를 확인하지 못했습니다", exception)
        }
        check(policy == NO_EVICTION) { "랭킹 Redis의 maxmemory-policy는 noeviction이어야 합니다(현재 $policy)" }
    }

    companion object {
        private const val NO_EVICTION = "noeviction"
        private const val LOOPBACK = "loopback"
        private val LOOPBACK_HOSTS = setOf("localhost", "127.0.0.1", "::1", "[::1]", "0.0.0.0")
    }
}
