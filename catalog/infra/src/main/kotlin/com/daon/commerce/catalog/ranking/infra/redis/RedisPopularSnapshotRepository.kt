package com.daon.commerce.catalog.ranking.infra.redis

import com.daon.commerce.catalog.ranking.application.RankingPolicy
import com.daon.commerce.catalog.ranking.application.port.PopularSnapshotRepository
import com.daon.commerce.catalog.ranking.domain.PopularProduct
import com.daon.commerce.catalog.ranking.domain.PopularSnapshot
import com.daon.commerce.catalog.ranking.domain.RankingLockName
import com.daon.commerce.catalog.ranking.domain.SnapshotSaveOutcome
import com.daon.commerce.catalog.ranking.infra.redis.dto.StoredPopularProduct
import org.slf4j.LoggerFactory
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.stereotype.Component
import tools.jackson.core.JacksonException
import tools.jackson.databind.ObjectMapper
import java.time.Instant

@Component
class RedisPopularSnapshotRepository(
    private val stringRedisTemplate: StringRedisTemplate,
    private val objectMapper: ObjectMapper,
    private val rankingPolicy: RankingPolicy,
) : PopularSnapshotRepository {
    private val log = LoggerFactory.getLogger(javaClass)

    override fun find(): PopularSnapshot? {
        val fields = stringRedisTemplate.opsForHash<String, String>().entries(RankingKeys.SNAPSHOT)
        val builtAt = fields[BUILT_AT] ?: return null
        val softUntil = fields[SOFT_UNTIL] ?: return null
        val body = fields[BODY] ?: return null
        try {
            return PopularSnapshot(
                builtAt = Instant.ofEpochMilli(builtAt.toLong()),
                softUntil = Instant.ofEpochMilli(softUntil.toLong()),
                items = objectMapper
                    .readValue(body, Array<StoredPopularProduct>::class.java)
                    .map { stored ->
                        PopularProduct(productId = stored.productId, name = stored.name, price = stored.price)
                    },
            )
        } catch (exception: JacksonException) {
            log.warn("popular snapshot body is unreadable: {}", exception.javaClass.simpleName)
            return null
        }
    }

    override fun save(
        snapshot: PopularSnapshot,
        lockToken: String,
    ): SnapshotSaveOutcome {
        val body = objectMapper.writeValueAsString(
            snapshot.items.map { item ->
                StoredPopularProduct(productId = item.productId, name = item.name, price = item.price)
            },
        )
        val reply = stringRedisTemplate.execute(
            LuaScripts.saveSnapshot,
            listOf(RankingKeys.lock(RankingLockName.REFRESH), RankingKeys.SNAPSHOT),
            lockToken,
            snapshot.builtAt.toEpochMilli().toString(),
            snapshot.softUntil.toEpochMilli().toString(),
            body,
            rankingPolicy.hardTtl.toMillis().toString(),
        )
        return SnapshotSaveOutcome.valueOf(checkNotNull(reply))
    }

    companion object {
        private const val BUILT_AT = "builtAt"
        private const val SOFT_UNTIL = "softUntil"
        private const val BODY = "body"
    }
}
