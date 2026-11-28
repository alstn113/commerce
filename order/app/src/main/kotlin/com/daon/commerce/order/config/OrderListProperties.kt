package com.daon.commerce.order.config

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

@ConfigurationProperties("commerce.order-list")
data class OrderListProperties(val queryTimeout: Duration = Duration.ofSeconds(1)) {
    init {
        require(queryTimeout.toMillis() in 1..Int.MAX_VALUE) {
            "commerce.order-list.query-timeout은 1밀리초 이상이어야 합니다"
        }
    }
}
