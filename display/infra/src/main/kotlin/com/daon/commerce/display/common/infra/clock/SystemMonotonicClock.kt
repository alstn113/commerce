package com.daon.commerce.display.common.infra.clock

import com.daon.commerce.display.common.application.MonotonicClock

class SystemMonotonicClock : MonotonicClock {
    override fun nanoTime(): Long {
        return System.nanoTime()
    }
}
