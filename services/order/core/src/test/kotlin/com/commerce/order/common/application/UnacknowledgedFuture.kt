package com.commerce.order.common.application

import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

class UnacknowledgedFuture(private val monotonicClock: FakeMonotonicClock) : CompletableFuture<Unit>() {
    override fun get(timeout: Long, unit: TimeUnit) {
        monotonicClock.advance(Duration.ofNanos(unit.toNanos(timeout)))
        throw TimeoutException()
    }
}
