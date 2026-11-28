package com.daon.commerce.system.support

import com.daon.commerce.display.common.application.port.MonotonicClockPort
import java.time.Duration
import java.util.concurrent.atomic.AtomicLong

object TestMonotonicClock : MonotonicClockPort {
    private val skippedNanos = AtomicLong()

    fun skip(duration: Duration) {
        skippedNanos.addAndGet(duration.toNanos())
    }

    override fun nanoTime(): Long {
        return System.nanoTime() + skippedNanos.get()
    }
}
