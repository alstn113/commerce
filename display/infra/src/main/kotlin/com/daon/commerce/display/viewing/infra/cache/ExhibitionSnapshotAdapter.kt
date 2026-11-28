package com.daon.commerce.display.viewing.infra.cache

import com.daon.commerce.display.viewing.application.port.ExhibitionSnapshotPort
import com.daon.commerce.display.viewing.domain.ExhibitionSnapshot
import com.daon.commerce.display.viewing.domain.SnapshotSaveOutcome
import com.daon.commerce.display.viewing.infra.redis.RedisExhibitionSnapshotStore
import org.springframework.stereotype.Component

@Component
class ExhibitionSnapshotAdapter(
    private val localExhibitionSnapshotCache: LocalExhibitionSnapshotCache,
    private val redisExhibitionSnapshotStore: RedisExhibitionSnapshotStore,
) : ExhibitionSnapshotPort {
    override fun findLocal(exhibitionId: Long): ExhibitionSnapshot? {
        return localExhibitionSnapshotCache.find(exhibitionId)
    }

    override fun findShared(exhibitionId: Long): ExhibitionSnapshot? {
        val shared = redisExhibitionSnapshotStore.find(exhibitionId) ?: return null
        localExhibitionSnapshotCache.put(shared)
        return shared
    }

    override fun save(snapshot: ExhibitionSnapshot): SnapshotSaveOutcome {
        val body = redisExhibitionSnapshotStore.encode(snapshot)
        localExhibitionSnapshotCache.put(snapshot)
        return redisExhibitionSnapshotStore.save(snapshot, body)
    }
}
