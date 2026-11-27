package com.daon.commerce.order.config

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

@ConfigurationProperties("commerce.product-read")
data class ProductReadProperties(
    val lookupConcurrency: Int = 6,
    val scanConcurrency: Int = 1,
    val searchConcurrency: Int = 3,
    val queryTimeout: Duration = Duration.ofSeconds(3),
    val lookupQueryTimeout: Duration = Duration.ofSeconds(1),
) {
    init {
        require(lookupConcurrency >= 1) { "commerce.product-read.lookup-concurrency는 1 이상이어야 합니다" }
        require(scanConcurrency >= 1) { "commerce.product-read.scan-concurrency는 1 이상이어야 합니다" }
        require(searchConcurrency >= 1) { "commerce.product-read.search-concurrency는 1 이상이어야 합니다" }
        require(queryTimeout.toMillis() in 1..Int.MAX_VALUE) {
            "commerce.product-read.query-timeout은 1밀리초 이상이어야 합니다"
        }
        require(lookupQueryTimeout.toMillis() in 1..Int.MAX_VALUE) {
            "commerce.product-read.lookup-query-timeout은 1밀리초 이상이어야 합니다"
        }
    }

    fun requireWithin(connectionPoolSize: Int) {
        val total = lookupConcurrency + scanConcurrency + searchConcurrency
        require(total < connectionPoolSize) {
            "commerce.product-read의 동시 실행 합($total)은 DB 커넥션 풀($connectionPoolSize)보다 작아야 합니다"
        }
    }
}
