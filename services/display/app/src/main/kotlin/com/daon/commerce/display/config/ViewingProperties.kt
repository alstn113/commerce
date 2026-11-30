package com.daon.commerce.display.config

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

@ConfigurationProperties("display")
data class ViewingProperties(val head: Head = Head(), val cache: Cache = Cache(), val clock: Clock = Clock()) {
    data class Head(val lease: Duration = Duration.ofSeconds(10)) {
        init {
            require(lease.toMillis() >= 1) { "display.head.lease는 1밀리초 이상이어야 합니다" }
        }
    }

    data class Cache(
        val softTtl: Duration = Duration.ofSeconds(30),
        val softJitter: Duration = Duration.ofSeconds(5),
        val maxCardAge: Duration = Duration.ofSeconds(120),
        val maxSoldOutAge: Duration = Duration.ofSeconds(60),
        val assemblyDeadline: Duration = Duration.ofMillis(1_500),
        val failurePause: Duration = Duration.ofSeconds(2),
        val attemptGap: Duration = Duration.ofSeconds(5),
        val queueCapacity: Int = 32,
        val chunkSize: Int = 100,
        val maxAge: Duration = Duration.ofSeconds(3),
        val primeAhead: Duration = Duration.ofSeconds(60),
    ) {
        init {
            require(queueCapacity >= 1) { "display.cache.queue-capacity는 1 이상이어야 합니다" }
            require(chunkSize in 1..MAX_CHUNK_SIZE) { "display.cache.chunk-size는 1~100이어야 합니다" }
            require(assemblyDeadline.toMillis() >= 1) { "display.cache.assembly-deadline은 1밀리초 이상이어야 합니다" }
        }
    }

    data class Clock(val checkEnabled: Boolean = true, val tolerance: Duration = Duration.ofSeconds(1))

    companion object {
        const val MAX_CHUNK_SIZE = 100
    }
}
