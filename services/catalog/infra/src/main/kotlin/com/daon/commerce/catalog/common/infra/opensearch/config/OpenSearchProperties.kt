package com.daon.commerce.catalog.common.infra.opensearch.config

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

@ConfigurationProperties("catalog.opensearch")
data class OpenSearchProperties(
    val uri: String,
    val connectTimeout: Duration = Duration.ofSeconds(1),
    val responseTimeout: Duration = Duration.ofSeconds(10),
    val searchTimeout: Duration = Duration.ofMillis(250),
    val connectionRequestTimeout: Duration = Duration.ofMillis(100),
    val replicas: Int = 1,
    val bulkRetryAttempts: Int = 5,
    val bulkRetryInitialBackoff: Duration = Duration.ofMillis(100),
    val bulkRetryMaxBackoff: Duration = Duration.ofSeconds(2),
) {
    init {
        require(searchTimeout.isPositive) { "catalog.opensearch.search-timeout은 0보다 커야 합니다" }
        require(connectionRequestTimeout.isPositive) {
            "catalog.opensearch.connection-request-timeout은 0보다 커야 합니다"
        }
        require(replicas >= 0) { "catalog.opensearch.replicas는 음수일 수 없습니다" }
        require(bulkRetryAttempts >= 0) { "catalog.opensearch.bulk-retry-attempts는 음수일 수 없습니다" }
        require(!bulkRetryInitialBackoff.isNegative && bulkRetryMaxBackoff >= bulkRetryInitialBackoff) {
            "catalog.opensearch.bulk-retry-max-backoff는 initial-backoff 이상이어야 합니다"
        }
    }
}
