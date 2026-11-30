package com.daon.commerce.display.viewing.application

import com.daon.commerce.display.common.application.MonotonicClock

class AssemblyBudget(private val deadlineNanos: Long, private val monotonicClock: MonotonicClock) {
    fun isExhausted(): Boolean {
        return deadlineNanos - monotonicClock.nanoTime() <= 0
    }
}
