package com.commerce.catalog.ranking.infra.redis.config

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties("catalog.ranking.redis")
data class RankingRedisProperties(val requireNoeviction: Boolean = true)
