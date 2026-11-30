package com.daon.commerce.display.viewing.infra.cache.config

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

@ConfigurationProperties("display.cache")
data class SnapshotCacheProperties(
    val redisTtl: Duration = Duration.ofSeconds(125),
    val maxBodyBytes: Int = 131_072,
    val localMaxEntries: Long = 1_000,
    val localTtl: Duration = Duration.ofMinutes(5),
) {
    init {
        require(redisTtl.toMillis() >= 1) { "display.cache.redis-ttl은 1밀리초 이상이어야 합니다" }
        require(maxBodyBytes >= 1) { "display.cache.max-body-bytes는 1 이상이어야 합니다" }
        require(localMaxEntries >= 1) { "display.cache.local-max-entries는 1 이상이어야 합니다" }
    }
}
