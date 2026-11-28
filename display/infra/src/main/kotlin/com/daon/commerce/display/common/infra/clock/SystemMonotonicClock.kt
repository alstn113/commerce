package com.daon.commerce.display.common.infra.clock

import com.daon.commerce.display.common.application.port.MonotonicClockPort
import org.springframework.stereotype.Component

@Component
class SystemMonotonicClock : MonotonicClockPort {
    override fun nanoTime(): Long {
        return System.nanoTime()
    }
}
