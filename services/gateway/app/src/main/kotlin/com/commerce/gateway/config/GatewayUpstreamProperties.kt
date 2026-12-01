package com.commerce.gateway.config

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties("gateway.upstream")
data class GatewayUpstreamProperties(val order: String)
