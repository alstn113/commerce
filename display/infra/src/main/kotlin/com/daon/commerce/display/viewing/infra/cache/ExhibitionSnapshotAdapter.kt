package com.daon.commerce.display.viewing.infra.cache

import com.daon.commerce.display.viewing.application.ViewingStatistics
import com.daon.commerce.display.viewing.application.port.ExhibitionSnapshotPort
import com.daon.commerce.display.viewing.domain.ExhibitionSnapshot
import com.daon.commerce.display.viewing.domain.SnapshotSaveOutcome
import com.daon.commerce.display.viewing.domain.ViewingMetric
import com.daon.commerce.display.viewing.infra.redis.RedisExhibitionSnapshotStore
import org.springframework.dao.DataAccessException
import org.springframework.stereotype.Component

@Component
class ExhibitionSnapshotAdapter(
    private val localExhibitionSnapshotCache: LocalExhibitionSnapshotCache,
    private val redisExhibitionSnapshotStore: RedisExhibitionSnapshotStore,
    private val viewingStatistics: ViewingStatistics,
) : ExhibitionSnapshotPort {
    override fun findLocal(exhibitionId: Long): ExhibitionSnapshot? {
        return localExhibitionSnapshotCache.find(exhibitionId)
    }

    override fun findShared(exhibitionId: Long): ExhibitionSnapshot? {
        val shared = try {
            redisExhibitionSnapshotStore.find(exhibitionId)
        } catch (exception: DataAccessException) {
            viewingStatistics.count(ViewingMetric.CACHE_REQUESTS, LAYER_REDIS, RESULT_ERROR)
            throw exception
        }
        if (shared == null) {
            viewingStatistics.count(ViewingMetric.CACHE_REQUESTS, LAYER_REDIS, RESULT_MISS)
            return null
        }
        viewingStatistics.count(ViewingMetric.CACHE_REQUESTS, LAYER_REDIS, RESULT_HIT)
        localExhibitionSnapshotCache.put(shared)
        return shared
    }

    override fun ensureStorable(snapshot: ExhibitionSnapshot) {
        redisExhibitionSnapshotStore.encode(snapshot)
    }

    override fun save(snapshot: ExhibitionSnapshot): SnapshotSaveOutcome {
        val body = redisExhibitionSnapshotStore.encode(snapshot)
        val outcome = try {
            redisExhibitionSnapshotStore.save(snapshot, body)
        } catch (exception: DataAccessException) {
            localExhibitionSnapshotCache.put(snapshot)
            throw exception
        }
        if (outcome == SnapshotSaveOutcome.SAVED) {
            localExhibitionSnapshotCache.put(snapshot)
        }
        return outcome
    }

    companion object {
        private const val LAYER_REDIS = "redis"
        private const val RESULT_HIT = "hit"
        private const val RESULT_MISS = "miss"
        private const val RESULT_ERROR = "error"
    }
}
