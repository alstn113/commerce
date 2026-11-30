package com.daon.commerce.system.support

import java.time.Duration

fun pollAssertion(
    timeout: Duration = Duration.ofSeconds(DEFAULT_TIMEOUT_SECONDS),
    pollInterval: Duration = Duration.ofMillis(DEFAULT_POLL_INTERVAL_MILLIS),
    block: () -> Unit,
) {
    val deadline = System.nanoTime() + timeout.toNanos()
    while (true) {
        try {
            return block()
        } catch (error: AssertionError) {
            if (System.nanoTime() > deadline) {
                throw error
            }
        }
        Thread.sleep(pollInterval.toMillis())
    }
}

private const val DEFAULT_TIMEOUT_SECONDS = 30L
private const val DEFAULT_POLL_INTERVAL_MILLIS = 100L
