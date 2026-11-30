package com.daon.commerce.catalog.common.infra.order.config

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

@ConfigurationProperties("catalog.order")
data class OrderProductProperties(
    val baseUrl: String,
    val serviceToken: String,
    val connectTimeout: Duration = Duration.ofMillis(500),
    val lookupTimeout: Duration = Duration.ofMillis(300),
    val fallbackTimeout: Duration = Duration.ofMillis(600),
    val scanTimeout: Duration = Duration.ofSeconds(10),
    val maxConcurrentLookups: Int = 6,
    val maxConcurrentFallbacks: Int = 3,
) {
    init {
        require(baseUrl.isNotBlank()) { "catalog.order.base-url을 설정해야 합니다" }
        require(serviceToken.isNotBlank()) { "catalog.order.service-token을 설정해야 합니다" }
        require(lookupTimeout.isPositive && fallbackTimeout.isPositive && scanTimeout.isPositive) {
            "catalog.order의 timeout은 0보다 커야 합니다"
        }
        require(maxConcurrentLookups >= 1 && maxConcurrentFallbacks >= 1) {
            "catalog.order의 max-concurrent 값은 1 이상이어야 합니다"
        }
    }
}
