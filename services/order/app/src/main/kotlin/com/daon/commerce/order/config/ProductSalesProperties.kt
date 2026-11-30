package com.daon.commerce.order.config

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

@ConfigurationProperties("commerce.product-sales")
data class ProductSalesProperties(
    val maxWindow: Duration = Duration.ofHours(24),
    val defaultPageOrders: Int = 2_000,
    val maxPageOrders: Int = 5_000,
    val maxTopLimit: Int = 500,
    val pageConcurrency: Int = 2,
    val topConcurrency: Int = 1,
    val queryTimeout: Duration = Duration.ofSeconds(10),
) {
    init {
        require(maxWindow.isPositive) { "commerce.product-sales.max-window는 0보다 커야 합니다" }
        require(defaultPageOrders in 1..maxPageOrders) {
            "commerce.product-sales.default-page-orders는 1 이상 max-page-orders 이하여야 합니다"
        }
        require(maxTopLimit >= 1) { "commerce.product-sales.max-top-limit는 1 이상이어야 합니다" }
        require(pageConcurrency >= 1) { "commerce.product-sales.page-concurrency는 1 이상이어야 합니다" }
        require(topConcurrency >= 1) { "commerce.product-sales.top-concurrency는 1 이상이어야 합니다" }
        require(queryTimeout.toMillis() in 1..Int.MAX_VALUE) {
            "commerce.product-sales.query-timeout은 1밀리초 이상이어야 합니다"
        }
    }
}
