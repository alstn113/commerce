package com.daon.commerce.coupon.config

class FixedWindowLimiter(
    private val perSecond: Int,
    private val nowNanos: () -> Long = System::nanoTime,
) {
    private var window = Long.MIN_VALUE
    private var used = 0

    @Synchronized
    fun tryAcquire(): Boolean {
        val currentWindow = Math.floorDiv(nowNanos(), NANOS_PER_SECOND)
        if (currentWindow != window) {
            window = currentWindow
            used = 0
        }
        if (used >= perSecond) {
            return false
        }
        used++
        return true
    }

    companion object {
        private const val NANOS_PER_SECOND = 1_000_000_000L
    }
}
