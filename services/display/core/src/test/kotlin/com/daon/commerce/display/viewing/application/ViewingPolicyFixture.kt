package com.daon.commerce.display.viewing.application

import java.time.Duration

fun viewingPolicyOf(queueCapacity: Int = 32, chunkSize: Int = 100): ViewingPolicy {
    return ViewingPolicy(
        softTtl = Duration.ofSeconds(30),
        softJitter = Duration.ofSeconds(5),
        maxCardAge = Duration.ofSeconds(120),
        maxSoldOutAge = Duration.ofSeconds(60),
        assemblyDeadline = Duration.ofMillis(1_500),
        failurePause = Duration.ofSeconds(2),
        attemptGap = Duration.ofSeconds(5),
        queueCapacity = queueCapacity,
        chunkSize = chunkSize,
        headLease = Duration.ofSeconds(10),
        clockTolerance = Duration.ofSeconds(1),
        maxResponseMaxAge = Duration.ofSeconds(3),
        primeAhead = Duration.ofSeconds(60),
    )
}
