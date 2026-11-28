package com.daon.commerce.display.common.application.port

interface MonotonicClockPort {
    fun nanoTime(): Long
}
