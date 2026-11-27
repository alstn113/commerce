package com.daon.commerce.catalog.common.infra.opensearch.config

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

@ConfigurationProperties("catalog.opensearch")
data class OpenSearchProperties(
    val uri: String,
    val connectTimeout: Duration = Duration.ofSeconds(1),
    val responseTimeout: Duration = Duration.ofSeconds(10),
)
