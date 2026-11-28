package com.daon.commerce.display.viewing.application

import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.concurrent.atomic.AtomicReference

class FakeClock(start: Instant = Instant.parse("2026-12-01T00:00:00Z")) : Clock() {
    private val now = AtomicReference(start)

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
