package com.daon.commerce.display.viewing.infra.order.config

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

@ConfigurationProperties("display.order")
data class OrderDisplayProperties(
    val baseUrl: String,
    val serviceToken: String,
    val connectTimeout: Duration = Duration.ofMillis(300),
    val readTimeout: Duration = Duration.ofMillis(700),
) {
    init {
        require(baseUrl.isNotBlank()) { "display.order.base-url을 설정해야 합니다" }
        require(serviceToken.isNotBlank()) { "display.order.service-token을 설정해야 합니다" }
    }
}
