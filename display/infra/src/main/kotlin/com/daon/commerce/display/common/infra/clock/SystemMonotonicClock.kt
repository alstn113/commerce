package com.daon.commerce.display.common.infra.clock

import com.daon.commerce.display.common.application.port.MonotonicClockPort

class SystemMonotonicClock : MonotonicClockPort {
    override fun nanoTime(): Long {
        return System.nanoTime()
    }
}
