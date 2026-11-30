package com.commerce.system.support

import com.commerce.support.Containers
import org.testcontainers.containers.GenericContainer

object CatalogEnv {
    private const val RANKING_REDIS_MAX_MEMORY = "256mb"

    val rankingRedis: GenericContainer<*> by lazy {
        Containers
            .valkeyWithMemoryLimit(RANKING_REDIS_MAX_MEMORY, "noeviction")
            .also { container -> container.start() }
    }
}
