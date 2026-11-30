package com.daon.commerce.system.support

import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.concurrent.atomic.AtomicReference

object TestClock : Clock() {
    private val startInstant = Instant.parse("2026-11-26T03:00:00Z")
    private val now = AtomicReference(startInstant)

    fun reset() {
        now.set(startInstant)
    }

    fun advance(duration: Duration) {
        now.updateAndGet { current -> current.plus(duration) }
    }

    override fun instant(): Instant {
        return now.get()
    }

    override fun getZone(): ZoneId {
        return ZoneOffset.UTC
    }

    override fun withZone(zone: ZoneId?): Clock {
        return this
    }
}
