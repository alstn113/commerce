package com.commerce.support

import java.time.Duration

private const val DEFAULT_TIMEOUT_MILLIS = 15_000L
private const val POLL_INTERVAL_MILLIS = 100L

fun eventually(
    timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS,
    pollIntervalMillis: Long = POLL_INTERVAL_MILLIS,
    block: () -> Unit,
) {
    val deadline = System.nanoTime() + Duration.ofMillis(timeoutMillis).toNanos()
    while (true) {
        try {
            return block()
        } catch (error: AssertionError) {
            if (System.nanoTime() > deadline) {
                throw error
            }
        }
        Thread.sleep(pollIntervalMillis)
    }
}

fun consistently(durationMillis: Long, block: () -> Unit) {
    val deadline = System.nanoTime() + Duration.ofMillis(durationMillis).toNanos()
    while (System.nanoTime() < deadline) {
        block()
        Thread.sleep(POLL_INTERVAL_MILLIS)
    }
}
