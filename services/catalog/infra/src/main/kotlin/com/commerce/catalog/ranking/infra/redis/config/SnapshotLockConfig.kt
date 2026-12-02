package com.commerce.catalog.ranking.infra.redis.config

import net.javacrumbs.shedlock.core.LockProvider
import net.javacrumbs.shedlock.provider.redis.spring.RedisLockProvider
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.data.redis.core.StringRedisTemplate

@Configuration(proxyBeanMethods = false)
class SnapshotLockConfig {
    @Bean
    fun lockProvider(stringRedisTemplate: StringRedisTemplate): LockProvider {
        return RedisLockProvider(stringRedisTemplate, LOCK_ENVIRONMENT, LOCK_KEY_PREFIX)
    }

    private companion object {
        const val LOCK_ENVIRONMENT = "catalog"
        const val LOCK_KEY_PREFIX = "job-lock"
    }
}
