package com.commerce.display.common.infra.clock

import com.commerce.display.common.application.MonotonicClock

class SystemMonotonicClock : MonotonicClock {
    override fun nanoTime(): Long {
        return System.nanoTime()
    }
}
