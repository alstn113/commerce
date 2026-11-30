package com.daon.commerce.system.support

import com.daon.commerce.catalog.ranking.application.RankingPolicy
import com.daon.commerce.catalog.ranking.infra.redis.RankingKeys
import org.springframework.data.redis.core.StringRedisTemplate

object RankingScores {
    private val stringRedisTemplate: StringRedisTemplate
        get() {
            return RankingEnv.app.getBean(StringRedisTemplate::class.java)
        }

    private val rankingPolicy: RankingPolicy
        get() {
            return RankingEnv.app.getBean(RankingPolicy::class.java)
        }

    fun inWindow(): Map<Long, Long> {
        val totals = mutableMapOf<Long, Long>()
        rankingPolicy.window.bucketsAt(TestClock.instant()).forEach { bucket ->
            inBucket(bucket).forEach { (productId, score) ->
                totals[productId] = (totals[productId] ?: 0L) + score
            }
        }
        return totals.filterValues { score -> score > 0 }
    }

    fun inBucket(bucket: Long): Map<Long, Long> {
        val entries = stringRedisTemplate.opsForZSet().rangeWithScores(RankingKeys.bucket(bucket), 0, -1).orEmpty()
        return entries.associate { entry ->
            RankingKeys.productIdOf(checkNotNull(entry.value)) to checkNotNull(entry.score).toLong()
        }
    }
}
