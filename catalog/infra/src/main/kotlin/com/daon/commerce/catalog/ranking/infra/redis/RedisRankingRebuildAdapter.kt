package com.daon.commerce.catalog.ranking.infra.redis

import com.daon.commerce.catalog.ranking.application.RankingPolicy
import com.daon.commerce.catalog.ranking.application.port.RankingRebuildRepository
import com.daon.commerce.catalog.ranking.domain.PublishOutcome
import com.daon.commerce.catalog.ranking.domain.RankingLockName
import com.daon.commerce.catalog.ranking.domain.SoldItem
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.stereotype.Component
import java.time.Duration
import java.time.Instant

@Component
class RedisRankingRebuildAdapter(
    private val stringRedisTemplate: StringRedisTemplate,
    private val rankingPolicy: RankingPolicy,
) : RankingRebuildRepository {
    override fun readyAt(): Instant? {
        val readyAt = stringRedisTemplate.opsForHash<String, String>().get(RankingKeys.META, READY_AT) ?: return null
        return Instant.ofEpochMilli(readyAt.toLong())
    }

    override fun begin(
        runId: String,
        lockToken: String,
    ): Boolean {
        val keys = listOf(RankingKeys.lock(RankingLockName.REBUILD), RankingKeys.REBUILDING)
        val reply = stringRedisTemplate.execute(
            LuaScripts.rebuildBegin,
            keys,
            lockToken,
            runId,
            rankingPolicy.rebuildLease.toMillis().toString(),
        )
        return reply == 1L
    }

    override fun addPage(
        runId: String,
        bucket: Long,
        items: List<SoldItem>,
    ): Boolean {
        val arguments = mutableListOf(runId, rankingPolicy.rebuildLease.toMillis().toString())
        items.forEach { item ->
            arguments += RankingKeys.member(item.productId)
            arguments += item.quantity.toString()
        }
        val keys = listOf(RankingKeys.REBUILDING, RankingKeys.temporary(runId, bucket))
        return stringRedisTemplate.execute(LuaScripts.rebuildAdd, keys, *arguments.toTypedArray()) == 1L
    }

    override fun publish(
        runId: String,
        lockToken: String,
        buckets: List<Long>,
        now: Instant,
    ): PublishOutcome {
        val keys = mutableListOf(
            RankingKeys.lock(RankingLockName.REBUILD),
            RankingKeys.REBUILDING,
            RankingKeys.META,
        )
        val arguments = mutableListOf(lockToken, runId, now.toEpochMilli().toString())
        for (bucket in buckets) {
            keys += RankingKeys.temporary(runId, bucket)
            keys += RankingKeys.bucket(bucket)
            val lifetime = Duration.between(now, rankingPolicy.window.expiresAt(bucket))
            arguments += lifetime.toMillis().coerceAtLeast(1).toString()
        }
        val reply = stringRedisTemplate.execute(LuaScripts.rebuildPublish, keys, *arguments.toTypedArray())
        return PublishOutcome.valueOf(checkNotNull(reply))
    }

    override fun discard(
        runId: String,
        buckets: List<Long>,
    ) {
        val keys = listOf(RankingKeys.REBUILDING) + buckets.map { bucket -> RankingKeys.temporary(runId, bucket) }
        stringRedisTemplate.execute(LuaScripts.rebuildDiscard, keys, runId)
    }

    companion object {
        private const val READY_AT = "readyAt"
    }
}
