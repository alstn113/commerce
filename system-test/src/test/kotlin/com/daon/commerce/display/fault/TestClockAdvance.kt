package com.daon.commerce.display.fault

import com.daon.commerce.system.support.TestClock
import java.time.Duration

object TestClockAdvance {
    fun pastSoft() {
        TestClock.advance(Duration.ofSeconds(SOFT_PLUS_JITTER_SECONDS))
    }

    private const val SOFT_PLUS_JITTER_SECONDS = 36L
}
