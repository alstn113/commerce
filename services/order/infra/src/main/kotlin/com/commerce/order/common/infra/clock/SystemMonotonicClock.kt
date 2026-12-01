package com.commerce.order.common.infra.clock

import com.commerce.order.common.application.MonotonicClock

class SystemMonotonicClock : MonotonicClock {
    override fun nanoTime(): Long {
        return System.nanoTime()
    }
}
