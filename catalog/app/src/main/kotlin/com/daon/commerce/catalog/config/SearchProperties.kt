package com.daon.commerce.catalog.config

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties("catalog.search")
data class SearchProperties(val candidateMultiplier: Double = 1.5) {
    init {
        require(candidateMultiplier >= 1.0) { "catalog.search.candidate-multiplier는 1 이상이어야 합니다" }
    }
}
