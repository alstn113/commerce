package com.daon.commerce.system.support

import org.testcontainers.containers.GenericContainer

object DisplayContainers {
    const val DISPLAY_REDIS_PORT = 6379
    private const val DISPLAY_REDIS_MAX_MEMORY = "64mb"

    fun displayRedis(): GenericContainer<*> {
        return GenericContainer("redis:7.4-alpine")
            .withExposedPorts(DISPLAY_REDIS_PORT)
            .withCommand(
                "redis-server",
                "--maxmemory",
                DISPLAY_REDIS_MAX_MEMORY,
                "--maxmemory-policy",
                "allkeys-lru",
            )
    }
}
