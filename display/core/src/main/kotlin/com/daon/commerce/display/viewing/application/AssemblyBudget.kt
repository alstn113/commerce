package com.daon.commerce.display.viewing.application

import com.daon.commerce.display.common.application.port.MonotonicClockPort

class AssemblyBudget(private val deadlineNanos: Long, private val monotonicClockPort: MonotonicClockPort) {
    fun isExhausted(): Boolean {
        return deadlineNanos - monotonicClockPort.nanoTime() <= 0
    }
}
