package com.daon.commerce.order.config

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

@ConfigurationProperties("commerce.product-read")
data class ProductReadProperties(
    val lookupConcurrency: Int = 32,
    val scanConcurrency: Int = 1,
    val searchConcurrency: Int = 8,
    val queryTimeout: Duration = Duration.ofSeconds(3),
) {
    init {
        require(lookupConcurrency >= 1) { "commerce.product-read.lookup-concurrency는 1 이상이어야 합니다" }
        require(scanConcurrency >= 1) { "commerce.product-read.scan-concurrency는 1 이상이어야 합니다" }
        require(searchConcurrency >= 1) { "commerce.product-read.search-concurrency는 1 이상이어야 합니다" }
        require(queryTimeout.toMillis() in 1..Int.MAX_VALUE) {
            "commerce.product-read.query-timeout은 1밀리초 이상이어야 합니다"
        }
    }
}
