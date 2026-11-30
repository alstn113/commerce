package com.commerce.system.support

import org.testcontainers.containers.GenericContainer

object DisplayContainers {
    const val DISPLAY_REDIS_PORT = 6379
    private const val DISPLAY_REDIS_MAX_MEMORY = "64mb"

    fun displayRedis(): GenericContainer<*> {
        return GenericContainer(Images.valkey)
            .withExposedPorts(DISPLAY_REDIS_PORT)
            .withCommand(
                "valkey-server",
                "--maxmemory",
                DISPLAY_REDIS_MAX_MEMORY,
                "--maxmemory-policy",
                "allkeys-lru",
            )
    }
}
