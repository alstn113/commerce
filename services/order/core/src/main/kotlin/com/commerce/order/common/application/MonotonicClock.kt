package com.commerce.order.common.application

interface MonotonicClock {
    fun nanoTime(): Long
}
