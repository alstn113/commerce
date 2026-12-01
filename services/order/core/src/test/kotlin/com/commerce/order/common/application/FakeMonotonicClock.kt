package com.commerce.order.common.application

import java.time.Duration
import java.util.concurrent.atomic.AtomicLong

class FakeMonotonicClock : MonotonicClock {
    private val nanos = AtomicLong(START_NANOS)

    fun advance(duration: Duration) {
        nanos.addAndGet(duration.toNanos())
    }

    fun reset() {
        nanos.set(START_NANOS)
    }

    fun elapsed(): Duration {
        return Duration.ofNanos(nanos.get() - START_NANOS)
    }

    override fun nanoTime(): Long {
        return nanos.get()
    }

    companion object {
        private const val START_NANOS = 1_000_000_000_000L
    }
}
