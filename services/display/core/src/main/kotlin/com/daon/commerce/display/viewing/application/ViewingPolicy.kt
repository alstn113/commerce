package com.daon.commerce.display.viewing.application

import java.time.Duration

data class ViewingPolicy(
    val softTtl: Duration,
    val softJitter: Duration,
    val maxCardAge: Duration,
    val maxSoldOutAge: Duration,
    val assemblyDeadline: Duration,
    val failurePause: Duration,
    val attemptGap: Duration,
    val queueCapacity: Int,
    val chunkSize: Int,
    val headLease: Duration,
    val clockTolerance: Duration?,
    val maxResponseMaxAge: Duration,
    val primeAhead: Duration,
)
