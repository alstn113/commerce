package com.daon.commerce.catalog.ranking.infra.cache

import com.daon.commerce.catalog.ranking.application.port.PopularSnapshotPort
import com.daon.commerce.catalog.ranking.application.port.PopularSnapshotRepository
import com.daon.commerce.catalog.ranking.domain.PopularSnapshot
import com.daon.commerce.catalog.ranking.infra.cache.config.PopularCacheProperties
import com.github.benmanes.caffeine.cache.Caffeine
import org.slf4j.LoggerFactory
import org.springframework.dao.DataAccessException
import org.springframework.stereotype.Component
import java.util.Optional
import java.util.concurrent.atomic.AtomicReference

@Component
class LocalCachedPopularSnapshotAdapter(
    private val popularSnapshotRepository: PopularSnapshotRepository,
    popularCacheProperties: PopularCacheProperties,
) : PopularSnapshotPort {
    private val log = LoggerFactory.getLogger(javaClass)
    private val lastReadSnapshot = AtomicReference<PopularSnapshot?>()
    private val cache = Caffeine
        .newBuilder()
        .expireAfterWrite(popularCacheProperties.localTtl)
        .maximumSize(1)
        .build<String, Optional<PopularSnapshot>>()

    override fun current(): PopularSnapshot? {
        return cache.get(KEY) { load() }.orElse(null)
    }

    fun clear() {
        cache.invalidateAll()
    }

    private fun load(): Optional<PopularSnapshot> {
        try {
            val snapshot = popularSnapshotRepository.find()
            lastReadSnapshot.set(snapshot)
            return Optional.ofNullable(snapshot)
        } catch (exception: DataAccessException) {
            log.warn("popular snapshot read failed: {}", exception.javaClass.simpleName)
            return Optional.ofNullable(lastReadSnapshot.get())
        }
    }

    companion object {
        private const val KEY = "popular"
    }
}
