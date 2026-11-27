package com.daon.commerce.e2e

import java.time.Duration

private const val POLL_INTERVAL_MILLIS = 200L

fun eventually(
    timeoutMs: Long = 30_000,
    check: () -> Unit,
) {
    val deadline = System.nanoTime() + Duration.ofMillis(timeoutMs).toNanos()
    while (true) {
        try {
            return check()
        } catch (error: AssertionError) {
            if (System.nanoTime() > deadline) {
                throw error
            }
        }
        Thread.sleep(POLL_INTERVAL_MILLIS)
    }
}
