package com.daon.commerce.system.support

import com.daon.commerce.display.common.application.MonotonicClock
import java.time.Duration
import java.util.concurrent.atomic.AtomicLong

object TestMonotonicClock : MonotonicClock {
    private val skippedNanos = AtomicLong()

    fun skip(duration: Duration) {
        skippedNanos.addAndGet(duration.toNanos())
    }

    override fun nanoTime(): Long {
        return System.nanoTime() + skippedNanos.get()
    }
}
