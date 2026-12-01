package com.commerce.gateway.config

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties("commerce.rate-limit")
data class RateLimitProperties(val trustedProxyHops: Int = 0)
