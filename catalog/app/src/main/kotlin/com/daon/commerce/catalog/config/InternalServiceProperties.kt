package com.daon.commerce.catalog.config

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties("commerce")
data class InternalServiceProperties(val internalServiceToken: String) {
    init {
        require(internalServiceToken.isNotBlank()) { "commerce.internal-service-token을 설정해야 합니다" }
    }
}
