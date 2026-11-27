package com.daon.commerce.catalog.ranking.infra.redis

import com.daon.commerce.catalog.ranking.application.RankingPolicy
import com.daon.commerce.catalog.ranking.application.exception.InvalidOrderSaleException
import com.daon.commerce.catalog.ranking.application.exception.RankingStorageFullException
import com.daon.commerce.catalog.ranking.application.port.RankingBucketRepository
import com.daon.commerce.catalog.ranking.domain.ApplyOutcome
import com.daon.commerce.catalog.ranking.domain.RankedProduct
import com.daon.commerce.catalog.ranking.domain.SaleDirection
import com.daon.commerce.catalog.ranking.domain.SoldItem
import org.slf4j.LoggerFactory
import org.springframework.dao.DataAccessException
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.stereotype.Component
import java.time.Instant
import java.util.UUID

@Component
class RedisRankingBucketAdapter(
    private val stringRedisTemplate: StringRedisTemplate,
    private val rankingPolicy: RankingPolicy,
) : RankingBucketRepository {
    private val log = LoggerFactory.getLogger(javaClass)

    override fun apply(
        eventId: String,
        bucket: Long,
        now: Instant,
        direction: SaleDirection,
        items: List<SoldItem>,
    ): ApplyOutcome {
        val window = rankingPolicy.window
        val arguments = mutableListOf(
            now.toEpochMilli().toString(),
            bucket.toString(),
            window.bucketMillis.toString(),
            window.bucketCount.toString(),
            direction.sign.toString(),
            RankingKeys.TEMPORARY_PREFIX,
            rankingPolicy.rebuildLease.toMillis().toString(),
        )
        items.forEach { item ->
            arguments += RankingKeys.member(item.productId)
            arguments += item.quantity.toString()
        }
        val keys = listOf(RankingKeys.bucket(bucket), RankingKeys.applied(eventId), RankingKeys.REBUILDING)
        val reply = try {
            stringRedisTemplate.execute(LuaScripts.apply, keys, *arguments.toTypedArray())
        } catch (exception: DataAccessException) {
            if (exception.isOutOfMemory()) {
                log.error("ALERT ranking redis is out of memory, consumption stays blocked until memory is freed")
                throw RankingStorageFullException(exception)
            }
            throw exception
        }
        return when (reply) {
            "APPLIED" -> ApplyOutcome.APPLIED
            "DUPLICATE" -> ApplyOutcome.DUPLICATE
            "EXPIRED_BUCKET" -> ApplyOutcome.EXPIRED_BUCKET
            else -> throw InvalidOrderSaleException("ranking script rejected the event: $reply")
        }
    }

    override fun topCandidates(
        buckets: List<Long>,
        limit: Int,
    ): List<RankedProduct> {
        val keys = listOf(RankingKeys.union(UUID.randomUUID().toString())) + buckets.map { RankingKeys.bucket(it) }
        val reply = stringRedisTemplate.execute(LuaScripts.buildTop, keys, limit.toString()) ?: return emptyList()
        return reply
            .chunked(2)
            .map { pair ->
                RankedProduct(
                    productId = RankingKeys.productIdOf(pair[0].toString()),
                    score = pair[1].toString().toDouble().toLong(),
                )
            }
    }
}
