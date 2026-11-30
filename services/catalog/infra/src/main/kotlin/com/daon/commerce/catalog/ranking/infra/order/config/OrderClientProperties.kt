package com.daon.commerce.catalog.ranking.infra.order.config

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

@ConfigurationProperties("catalog.ranking.order")
data class OrderClientProperties(
    val baseUrl: String,
    val serviceToken: String,
    val connectTimeout: Duration = Duration.ofMillis(500),
    val readTimeout: Duration = Duration.ofSeconds(3),
    val maxConcurrentLookups: Int = 8,
    val maxConcurrentSalesPages: Int = 1,
) {
    init {
        require(baseUrl.isNotBlank()) { "catalog.ranking.order.base-url을 설정해야 합니다" }
        require(serviceToken.isNotBlank()) { "catalog.ranking.order.service-token을 설정해야 합니다" }
        require(maxConcurrentLookups >= 1) { "catalog.ranking.order.max-concurrent-lookups는 1 이상이어야 합니다" }
        require(maxConcurrentSalesPages >= 1) { "catalog.ranking.order.max-concurrent-sales-pages는 1 이상이어야 합니다" }
    }
}
