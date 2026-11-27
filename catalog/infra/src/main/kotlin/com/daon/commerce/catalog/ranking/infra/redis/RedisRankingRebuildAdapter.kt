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
        for (bucket in buckets) {
            val lifetime = Duration.between(now, rankingPolicy.window.expiresAt(bucket))
            val keys = listOf(
                RankingKeys.lock(RankingLockName.REBUILD),
                RankingKeys.REBUILDING,
                RankingKeys.temporary(runId, bucket),
                RankingKeys.bucket(bucket),
            )
            val reply = stringRedisTemplate.execute(
                LuaScripts.rebuildPublish,
                keys,
                lockToken,
                runId,
                lifetime.toMillis().coerceAtLeast(1).toString(),
            )
            if (reply == REJECTED) {
                return PublishOutcome.REJECTED
            }
        }
        finish(runId = runId, buckets = buckets, readyAt = now.toEpochMilli().toString())
        return PublishOutcome.PUBLISHED
    }

    override fun discard(
        runId: String,
        buckets: List<Long>,
    ) {
        finish(runId = runId, buckets = buckets, readyAt = "")
    }

    private fun finish(
        runId: String,
        buckets: List<Long>,
        readyAt: String,
    ) {
        val keys = listOf(RankingKeys.REBUILDING, RankingKeys.META) +
            buckets.map { bucket -> RankingKeys.temporary(runId, bucket) }
        stringRedisTemplate.execute(LuaScripts.rebuildFinish, keys, runId, readyAt)
    }

    companion object {
        private const val READY_AT = "readyAt"
        private const val REJECTED = "REJECTED"
    }
}
