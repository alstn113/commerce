package com.daon.commerce.display.viewing.infra.cache

import com.daon.commerce.display.viewing.domain.ExhibitionSnapshot
import com.daon.commerce.display.viewing.infra.cache.config.SnapshotCacheProperties
import com.github.benmanes.caffeine.cache.Caffeine
import org.springframework.stereotype.Component

@Component
class LocalExhibitionSnapshotCache(snapshotCacheProperties: SnapshotCacheProperties) {
    private val cache = Caffeine
        .newBuilder()
        .maximumSize(snapshotCacheProperties.localMaxEntries)
        .expireAfterWrite(snapshotCacheProperties.localTtl)
        .build<Long, ExhibitionSnapshot>()

    fun find(exhibitionId: Long): ExhibitionSnapshot? {
        return cache.getIfPresent(exhibitionId)
    }

    fun put(snapshot: ExhibitionSnapshot) {
        cache.asMap().merge(snapshot.exhibitionId, snapshot) { current, candidate ->
            if (candidate.isNewerThan(current)) candidate else current
        }
    }

    fun clear() {
        cache.invalidateAll()
    }
}
