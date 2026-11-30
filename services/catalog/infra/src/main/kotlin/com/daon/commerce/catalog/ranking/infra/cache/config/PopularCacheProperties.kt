package com.daon.commerce.catalog.ranking.infra.cache.config

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

@ConfigurationProperties("catalog.ranking.popular")
data class PopularCacheProperties(val localTtl: Duration = Duration.ofSeconds(2)) {
    init {
        require(localTtl.toMillis() > 0) { "catalog.ranking.popular.local-ttl은 0보다 커야 합니다" }
    }
}
