package com.daon.commerce.catalog.ranking.infra.redis.config

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties("catalog.ranking.redis")
data class RankingRedisProperties(
    val couponHost: String = "localhost",
    val couponPort: Int = 6379,
    val requireNoeviction: Boolean = true,
)
