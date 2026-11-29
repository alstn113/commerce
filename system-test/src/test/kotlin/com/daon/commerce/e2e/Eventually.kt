package com.daon.commerce.e2e

import com.daon.commerce.system.support.pollAssertion
import java.time.Duration

private const val POLL_INTERVAL_MILLIS = 200L

fun eventually(timeoutMs: Long = 30_000, check: () -> Unit) {
    pollAssertion(Duration.ofMillis(timeoutMs), Duration.ofMillis(POLL_INTERVAL_MILLIS), check)
}
