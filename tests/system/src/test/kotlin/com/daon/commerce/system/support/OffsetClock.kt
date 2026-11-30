package com.daon.commerce.system.support

import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

class OffsetClock(private val base: Clock, private val offset: Duration) : Clock() {
    override fun instant(): Instant {
        return base.instant().plus(offset)
    }

    override fun getZone(): ZoneId {
        return ZoneOffset.UTC
    }

    override fun withZone(zone: ZoneId?): Clock {
        return this
    }
}
